package com.amoled.gallery.ui

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amoled.gallery.GalleryApp
import com.amoled.gallery.data.AlbumFolder
import com.amoled.gallery.data.AlbumGroupingPolicy
import com.amoled.gallery.data.CustomCollection
import com.amoled.gallery.data.EventHighlight
import com.amoled.gallery.data.EventHighlightsEngine
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.MediaDateGroup
import com.amoled.gallery.data.MediaFilter
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.MediaStoreRepository
import com.amoled.gallery.data.SearchDateRange
import com.amoled.gallery.data.SearchFilterEngine
import com.amoled.gallery.data.SearchFilterState
import com.amoled.gallery.data.SearchMediaType
import com.amoled.gallery.data.SmartCollectionSummary
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.data.SmartTag
import com.amoled.gallery.data.SmartTagSummary
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.phase2.CleanerReport
import com.amoled.gallery.phase2.CleanerScanProgress
import com.amoled.gallery.phase2.FaceCluster
import com.amoled.gallery.phase2.FaceScanProgress
import com.amoled.gallery.phase2.OcrScanProgress
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.phase2.Phase2Result
import com.amoled.gallery.ui.editor.EditorTool
import com.amoled.gallery.util.BatchRenameOutcome
import com.amoled.gallery.util.CacheManager
import com.amoled.gallery.util.MediaRenameHelper
import com.amoled.gallery.util.SecureShareHelper
import com.amoled.gallery.util.VaultSecurityHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface GalleryDestination {
    data object Shell : GalleryDestination
    data class Viewer(
        val initialItemUri: String,
        val currentItemUri: String = initialItemUri,
        val itemUris: List<String> = listOf(initialItemUri),
    ) : GalleryDestination
    data class Editor(val item: MediaItem, val initialTool: EditorTool? = null) : GalleryDestination
    data object Settings : GalleryDestination
    data object Cleaner : GalleryDestination
    data object OcrSearch : GalleryDestination
    data class CollectionDetail(
        val title: String,
        val subtitle: String = "",
        val smartType: SmartCollectionType? = null,
        val smartTag: SmartTag? = null,
        val customCollection: CustomCollection? = null,
        val bucketId: String? = null,
        val faceClusterId: String? = null,
        val explicitItemUris: List<String>? = null,
    ) : GalleryDestination
}

sealed interface BackOutcome {
    data object Handled : BackOutcome
    data object ConfirmDiscardEditor : BackOutcome
    data object RequestExitConfirmation : BackOutcome
}

data class GalleryUiState(
    val isLoading: Boolean = false,
    val hasMediaPermission: Boolean = false,
    val settings: GallerySettings = GallerySettings(),
    val activeTab: StartupTab = StartupTab.PHOTOS,
    val destination: GalleryDestination = GalleryDestination.Shell,
    val filter: MediaFilter = MediaFilter.ALL,
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    val searchFilters: SearchFilterState = SearchFilterState(),
    val activeAlbumFilterName: String? = null,
    val selectMode: Boolean = false,
    val selectedUris: Set<String> = emptySet(),
    val othersDrawerExpanded: Boolean = true,
    val hiddenUnlockedThisSession: Boolean = false,
    val cacheSizeLabel: String = "0.0 MB",

    val allMedia: List<MediaItem> = emptyList(),
    val filteredPhotos: List<MediaItem> = emptyList(),
    val photoDateGroups: List<MediaDateGroup> = emptyList(),
    val pinnedAlbums: List<AlbumFolder> = emptyList(),
    val regularAlbums: List<AlbumFolder> = emptyList(),
    val othersAlbums: List<AlbumFolder> = emptyList(),
    val hiddenAlbums: List<AlbumFolder> = emptyList(),
    val smartCollections: List<SmartCollectionSummary> = emptyList(),
    val smartTags: List<SmartTagSummary> = emptyList(),
    val eventHighlights: List<EventHighlight> = emptyList(),
    val onThisDayCount: Int = 0,

    // On-device AI state
    val faceClusters: List<FaceCluster> = emptyList(),
    val hiddenFaceCount: Int = 0,
    val showHiddenPeople: Boolean = false,
    val faceScanProgress: FaceScanProgress = FaceScanProgress(0, 0, isRunning = false),
    val ocrProgress: OcrScanProgress = OcrScanProgress(0, 0, isRunning = false),
    val ocrIndexedCount: Int = 0,
    val cleanerReport: CleanerReport = CleanerReport(),
    val cleanerProgress: CleanerScanProgress = CleanerScanProgress(0, 0, isRunning = false),
)

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as GalleryApp
    private val settingsRepo = app.settingsRepository
    private val mediaRepo = app.mediaStoreRepository
    private val faceEngine = Phase2Registry.faceGroupingEngine
    private val ocrEngine = Phase2Registry.ocrSearchEngine
    private val qualityScanner = Phase2Registry.mediaQualityScanner

    // Single-flight mutex so heavy AI scans (Face / OCR / Cleaner) never thrash RAM/CPU simultaneously
    private val aiScanMutex = Mutex()
    private val derivedCache = DerivedMemoCache()

    private val _allMedia = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _isLoading = MutableStateFlow(false)
    private val _hasPermission = MutableStateFlow(false)
    private val _activeTab = MutableStateFlow(StartupTab.PHOTOS)
    private val _startupTabInitialized = MutableStateFlow(false)
    private val _destination = MutableStateFlow<GalleryDestination>(GalleryDestination.Shell)
    private val backStack = ArrayDeque<GalleryDestination>()

    private val _filter = MutableStateFlow(MediaFilter.ALL)
    private val _searchOpen = MutableStateFlow(false)
    private val _searchFilters = MutableStateFlow(SearchFilterState())
    private val _selectMode = MutableStateFlow(false)
    private val _selectedUris = MutableStateFlow<Set<String>>(emptySet())
    private val _othersExpanded = MutableStateFlow(true)
    private val _hiddenUnlocked = MutableStateFlow(false)
    private val _showHiddenPeople = MutableStateFlow(false)
    private val _cacheSizeLabel = MutableStateFlow("0.0 MB")

    private var faceScanJob: Job? = null
    private var ocrScanJob: Job? = null
    private var cleanerScanJob: Job? = null
    private var deltaRefreshJob: Job? = null
    private var mediaObserverRegistered = false

    // Stored outside uiState so scrolling never triggers app-wide recomposition
    var photosScrollIndex: Int = 0
        private set
    var photosScrollOffset: Int = 0
        private set

    fun savePhotosScrollPosition(index: Int, offset: Int) {
        photosScrollIndex = index.coerceAtLeast(0)
        photosScrollOffset = offset.coerceAtLeast(0)
    }

    private val mediaContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleDeltaRefresh()
        }
    }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    val settings: StateFlow<GallerySettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, GallerySettings())

    private val faceClusters: StateFlow<List<FaceCluster>> = faceEngine.observeClusters()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val faceScanProgress: StateFlow<FaceScanProgress> = faceEngine.observeScanProgress()
        .stateIn(viewModelScope, SharingStarted.Eagerly, FaceScanProgress(0, 0, isRunning = false))

    private val ocrIndex: StateFlow<Map<String, String>> = (ocrEngine?.observeIndex() ?: flowOf(emptyMap()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val ocrIndexMap: StateFlow<Map<String, String>> = ocrIndex

    private val ocrProgress: StateFlow<OcrScanProgress> = (ocrEngine?.observeProgress() ?: flowOf(OcrScanProgress(0, 0, false)))
        .stateIn(viewModelScope, SharingStarted.Eagerly, OcrScanProgress(0, 0, false))

    private val cleanerReport: StateFlow<CleanerReport> = (qualityScanner?.observeReport() ?: flowOf(CleanerReport()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, CleanerReport())

    private val cleanerProgress: StateFlow<CleanerScanProgress> = (qualityScanner?.observeProgress() ?: flowOf(CleanerScanProgress(0, 0, false)))
        .stateIn(viewModelScope, SharingStarted.Eagerly, CleanerScanProgress(0, 0, false))

    private val navState = combine(
        _activeTab,
        _destination,
        _filter,
        _searchOpen,
        _searchFilters,
    ) { tab, dest, filter, searchOpen, filters ->
        NavSnapshot(tab, dest, filter, searchOpen, filters)
    }

    private val interactionState = combine(
        _selectMode,
        _selectedUris,
        _othersExpanded,
        _hiddenUnlocked,
        _cacheSizeLabel,
    ) { selectMode, selected, othersExpanded, hiddenUnlocked, cacheLabel ->
        InteractionSnapshot(selectMode, selected, othersExpanded, hiddenUnlocked, cacheLabel)
    }

    private val faceAndOcrState = combine(
        faceClusters,
        faceScanProgress,
        _showHiddenPeople,
        ocrIndex,
        ocrProgress,
    ) { clusters, fProg, showHiddenPeople, ocrMap, oProg ->
        AiSnapshot(clusters, fProg, showHiddenPeople, ocrMap, oProg)
    }

    private val cleanerState = combine(cleanerReport, cleanerProgress) { report, progress ->
        report to progress
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        combine(_allMedia, _isLoading, _hasPermission, settings) { media, loading, perm, s ->
            MediaSnapshot(media, loading, perm, s)
        },
        combine(navState, interactionState) { n, i -> n to i },
        combine(faceAndOcrState, cleanerState) { ai, cl -> ai to cl },
    ) { mediaSnap, (nav, interaction), (ai, cleaner) ->
        val allMedia = mediaSnap.allMedia
        val currentSettings = mediaSnap.settings

        val showHidden = currentSettings.showHiddenAlbums && interaction.hiddenUnlocked
        val activeAlbumName = nav.searchFilters.bucketId?.let { id ->
            allMedia.firstOrNull { it.bucketId == id }?.bucketName
        }

        // Memoized derived computations so tapping tiles/selection/tabs never re-sorts or re-groups thousands of rows
        val derivedKey = DerivedCacheKey(
            mediaRef = allMedia,
            settings = currentSettings,
            filter = nav.filter,
            searchFilters = nav.searchFilters,
            showHidden = showHidden,
            ocrSize = ai.ocrMap.size,
        )
        val derived = derivedCache.getOrCompute(derivedKey) {
            val visibleMedia = allMedia.filter { item ->
                !SmartCollectionsEngine.isTrashed(item, currentSettings) &&
                    (!currentSettings.hiddenAlbumIds.contains(item.bucketId) || showHidden)
            }
            val query = nav.searchFilters.query.trim().lowercase()
            val filteredPhotos = visibleMedia.filter { item ->
                (nav.filter == MediaFilter.ALL || item.isCameraItem) &&
                    SearchFilterEngine.matches(
                        item = item,
                        filters = nav.searchFilters,
                        ocrLowerText = ai.ocrMap[item.uriString].orEmpty(),
                    )
            }
            val dateGroups = MediaStoreRepository.groupByDate(filteredPhotos)
            val groupedAlbums = allMedia
                .filterNot { SmartCollectionsEngine.isTrashed(it, currentSettings) }
                .groupBy { it.bucketId }
                .map { (bucketId, items) ->
                    val newest = items.maxByOrNull { maxOf(it.dateAddedSec, it.dateModifiedSec) }
                    val isHidden = currentSettings.hiddenAlbumIds.contains(bucketId)
                    AlbumFolder(
                        bucketId = bucketId,
                        name = newest?.bucketName ?: "Unsorted",
                        itemCount = items.size,
                        coverUri = newest?.uri,
                        isPinned = currentSettings.pinnedAlbumIds.contains(bucketId),
                        isInOthers = currentSettings.othersAlbumIds.contains(bucketId),
                        isHidden = isHidden,
                        latestDateSec = newest?.let { maxOf(it.dateAddedSec, it.dateModifiedSec) } ?: 0L,
                    )
                }
                .filter { album -> query.isEmpty() || album.name.lowercase().contains(query) }
                .sortedByDescending { it.latestDateSec }

            val nonHiddenAlbums = groupedAlbums.filterNot { it.isHidden }
            val hiddenAlbums = if (showHidden) groupedAlbums.filter { it.isHidden } else emptyList()
            val classifiedAlbums = AlbumGroupingPolicy.classify(
                nonHiddenAlbums = nonHiddenAlbums,
                pinnedIds = currentSettings.pinnedAlbumIds,
                explicitInOthersIds = currentSettings.othersAlbumIds,
                explicitOutsideOthersIds = currentSettings.explicitOutsideOthersAlbumIds,
            )

            DerivedGalleryData(
                filteredPhotos = filteredPhotos,
                dateGroups = dateGroups,
                pinnedAlbums = classifiedAlbums.pinned,
                mainAlbums = classifiedAlbums.main,
                othersAlbums = classifiedAlbums.others,
                hiddenAlbums = hiddenAlbums,
                smartCollections = SmartCollectionsEngine.summarizeAll(allMedia, currentSettings),
                smartTags = SmartCollectionsEngine.summarizeSmartTags(allMedia, currentSettings, ai.ocrMap),
                eventHighlights = EventHighlightsEngine.buildHighlights(allMedia, currentSettings),
                onThisDayCount = SmartCollectionsEngine.onThisDayItems(allMedia, currentSettings).size,
            )
        }

        val visibleFaceClusters = if (ai.showHiddenPeople) ai.clusters else ai.clusters.filterNot { it.isHidden }
        val hiddenFaceCount = ai.clusters.count { it.isHidden }

        GalleryUiState(
            isLoading = mediaSnap.isLoading,
            hasMediaPermission = mediaSnap.hasPermission,
            settings = currentSettings,
            activeTab = nav.tab,
            destination = nav.destination,
            filter = nav.filter,
            searchOpen = nav.searchOpen,
            searchQuery = nav.searchFilters.query,
            searchFilters = nav.searchFilters,
            activeAlbumFilterName = activeAlbumName,
            selectMode = interaction.selectMode,
            selectedUris = interaction.selectedUris,
            othersDrawerExpanded = interaction.othersExpanded,
            hiddenUnlockedThisSession = interaction.hiddenUnlocked,
            cacheSizeLabel = interaction.cacheSizeLabel,
            allMedia = allMedia,
            filteredPhotos = derived.filteredPhotos,
            photoDateGroups = derived.dateGroups,
            pinnedAlbums = derived.pinnedAlbums,
            regularAlbums = derived.mainAlbums,
            othersAlbums = derived.othersAlbums,
            hiddenAlbums = derived.hiddenAlbums,
            smartCollections = derived.smartCollections,
            smartTags = derived.smartTags,
            eventHighlights = derived.eventHighlights,
            onThisDayCount = derived.onThisDayCount,
            faceClusters = visibleFaceClusters,
            hiddenFaceCount = hiddenFaceCount,
            showHiddenPeople = ai.showHiddenPeople,
            faceScanProgress = ai.faceProgress,
            ocrProgress = ai.ocrProgress,
            ocrIndexedCount = ai.ocrMap.size,
            cleanerReport = cleaner.first,
            cleanerProgress = cleaner.second,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUiState())

    init {
        viewModelScope.launch {
            settings.collect { loaded ->
                if (!_startupTabInitialized.value) {
                    _activeTab.value = loaded.defaultStartupTab
                    _startupTabInitialized.value = true
                }
                if (!loaded.autoGroupFacesAndHdP2) {
                    cancelFaceScan()
                }
                // Auto-prune expired soft-trash entries honoring configured retention (7/15/30 days)
                val expired = SmartCollectionsEngine.expiredTrashUris(loaded)
                if (expired.isNotEmpty()) {
                    settingsRepo.restoreItemsFromTrash(expired)
                }
                val maxBytes = (loaded.cacheLimitGb * 1024f * 1024f * 1024f).toLong()
                val remaining = CacheManager.enforceLimit(app, maxBytes)
                _cacheSizeLabel.value = CacheManager.formatBytes(remaining)
            }
        }
        refreshCacheSize()
    }

    override fun onCleared() {
        super.onCleared()
        if (mediaObserverRegistered) {
            runCatching { app.contentResolver.unregisterContentObserver(mediaContentObserver) }
            mediaObserverRegistered = false
        }
    }

    private fun registerMediaObserverIfNeeded() {
        if (mediaObserverRegistered) return
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaContentObserver)
            app.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaContentObserver)
            mediaObserverRegistered = true
        }
    }

    private fun scheduleDeltaRefresh() {
        if (!_hasPermission.value) return
        deltaRefreshJob?.cancel()
        deltaRefreshJob = viewModelScope.launch {
            delay(450L)
            refreshMediaDelta()
        }
    }

    fun onPermissionResult(granted: Boolean) {
        _hasPermission.value = granted
        if (granted) {
            registerMediaObserverIfNeeded()
            refreshMedia()
        }
    }

    fun refreshMedia() {
        viewModelScope.launch {
            _isLoading.value = true
            val fullList = mediaRepo.loadMediaInBatches(initialBatchSize = 120) { batch ->
                _allMedia.value = batch
            }
            _isLoading.value = false
            if (settings.value.autoGroupFacesAndHdP2) {
                triggerFaceScan(fullList, silent = true, forceReIndex = false)
            }
        }
    }

    fun refreshMediaDelta() {
        viewModelScope.launch {
            val current = _allMedia.value
            val updated = mediaRepo.refreshDelta(current)
            if (updated !== current) {
                _allMedia.value = updated
            }
        }
    }

    fun ocrTextFor(uriString: String): String = ocrIndex.value[uriString].orEmpty()

    private fun pushDestination(target: GalleryDestination) {
        val current = _destination.value
        if (current != target) {
            backStack.addLast(current)
            _destination.value = target
        }
    }

    fun switchTab(tab: StartupTab) {
        backStack.clear()
        _activeTab.value = tab
        _destination.value = GalleryDestination.Shell
        clearSelection()
        if (tab == StartupTab.MEMORIES) {
            triggerAutoOcrIfNeeded()
        }
    }

    fun openSettings() = pushDestination(GalleryDestination.Settings)
    fun openCleaner() = pushDestination(GalleryDestination.Cleaner)
    fun openOcrSearch() = pushDestination(GalleryDestination.OcrSearch)

    fun openEditor(item: MediaItem, initialTool: EditorTool? = null) {
        clearSelection()
        pushDestination(GalleryDestination.Editor(item, initialTool))
    }

    fun openViewer(item: MediaItem, contextItems: List<MediaItem>) {
        val uris = if (contextItems.isNotEmpty()) contextItems.map { it.uriString } else listOf(item.uriString)
        pushDestination(
            GalleryDestination.Viewer(
                initialItemUri = item.uriString,
                currentItemUri = item.uriString,
                itemUris = uris,
            )
        )
    }

    fun updateViewerCurrentItem(item: MediaItem) {
        val current = _destination.value
        if (current is GalleryDestination.Viewer && current.currentItemUri != item.uriString) {
            _destination.value = current.copy(
                initialItemUri = item.uriString,
                currentItemUri = item.uriString,
            )
        }
    }

    fun openAlbumDetail(album: AlbumFolder) {
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = album.name,
                subtitle = "${album.itemCount} items",
                bucketId = album.bucketId,
            )
        )
    }

    fun openSmartCollection(type: SmartCollectionType) {
        val days = settings.value.trashRetentionDays
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = type.title,
                subtitle = if (type == SmartCollectionType.TRASH) "Auto-clears after $days days" else "Smart Collection",
                smartType = type,
            )
        )
    }

    fun openSmartTag(tag: SmartTag) {
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = tag.title,
                subtitle = "Smart Tag (Metadata + OCR)",
                smartTag = tag,
            )
        )
    }

    fun openEventHighlight(highlight: EventHighlight) {
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = highlight.title,
                subtitle = highlight.subtitle,
                explicitItemUris = highlight.itemUris,
            )
        )
    }

    fun openCustomCollection(collection: CustomCollection) {
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = collection.name,
                subtitle = "Custom · keyword: ${collection.keyword}",
                customCollection = collection,
            )
        )
    }

    fun openFaceCluster(cluster: FaceCluster) {
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = cluster.displayName,
                subtitle = "${cluster.itemUris.size} photos",
                faceClusterId = cluster.id,
            )
        )
    }

    fun navigateBack() {
        clearSelection()
        _destination.value = if (backStack.isNotEmpty()) backStack.removeLast() else GalleryDestination.Shell
    }

    fun handleSystemBack(hasEditorUnsavedChanges: Boolean): BackOutcome {
        return when (_destination.value) {
            is GalleryDestination.Editor -> {
                if (hasEditorUnsavedChanges) BackOutcome.ConfirmDiscardEditor
                else { navigateBack(); BackOutcome.Handled }
            }
            is GalleryDestination.Viewer,
            is GalleryDestination.Settings,
            is GalleryDestination.Cleaner,
            is GalleryDestination.OcrSearch -> {
                navigateBack()
                BackOutcome.Handled
            }
            is GalleryDestination.CollectionDetail -> {
                when {
                    _searchOpen.value -> { closeSearch(); BackOutcome.Handled }
                    _selectMode.value -> { clearSelection(); BackOutcome.Handled }
                    else -> { navigateBack(); BackOutcome.Handled }
                }
            }
            GalleryDestination.Shell -> {
                when {
                    _searchOpen.value -> { closeSearch(); BackOutcome.Handled }
                    _selectMode.value -> { clearSelection(); BackOutcome.Handled }
                    _activeTab.value != StartupTab.PHOTOS -> { _activeTab.value = StartupTab.PHOTOS; BackOutcome.Handled }
                    else -> BackOutcome.RequestExitConfirmation
                }
            }
        }
    }

    fun setFilter(filter: MediaFilter) { _filter.value = filter }

    fun toggleSearch() {
        val next = !_searchOpen.value
        _searchOpen.value = next
        if (next) {
            triggerAutoOcrIfNeeded()
        } else {
            _searchFilters.value = SearchFilterState()
        }
    }

    fun closeSearch() {
        _searchOpen.value = false
        _searchFilters.value = SearchFilterState()
    }

    fun updateSearchQuery(query: String) {
        _searchFilters.value = _searchFilters.value.copy(query = query)
    }

    fun setSearchMediaType(mediaType: SearchMediaType) {
        _searchFilters.value = _searchFilters.value.copy(mediaType = mediaType)
    }

    fun setSearchDateRange(dateRange: SearchDateRange) {
        _searchFilters.value = _searchFilters.value.copy(dateRange = dateRange)
    }

    fun setSearchBucketId(bucketId: String?) {
        _searchFilters.value = _searchFilters.value.copy(bucketId = bucketId)
    }

    fun clearSearchFilters() {
        _searchFilters.value = SearchFilterState()
    }

    fun toggleSelectMode() {
        val next = !_selectMode.value
        _selectMode.value = next
        if (!next) _selectedUris.value = emptySet()
    }

    fun onTileTapped(item: MediaItem, contextItems: List<MediaItem> = uiState.value.filteredPhotos) {
        if (_selectMode.value) toggleItemSelection(item)
        else openViewer(item, contextItems)
    }

    fun onTileLongPressed(item: MediaItem) {
        _selectMode.value = true
        toggleItemSelection(item)
    }

    fun toggleItemSelection(item: MediaItem) {
        val key = item.uriString
        val current = _selectedUris.value.toMutableSet()
        if (!current.add(key)) current.remove(key)
        _selectedUris.value = current
        if (current.isEmpty()) _selectMode.value = false
    }

    fun selectAll(items: List<MediaItem>) {
        _selectMode.value = true
        _selectedUris.value = items.map { it.uriString }.toSet()
    }

    fun clearSelection() {
        _selectMode.value = false
        _selectedUris.value = emptySet()
    }

    fun toggleOthersDrawer() { _othersExpanded.value = !_othersExpanded.value }
    fun toggleAlbumPinned(bucketId: String) { viewModelScope.launch { settingsRepo.toggleAlbumPinned(bucketId) } }

    fun setAlbumInOthers(bucketId: String, inOthers: Boolean) {
        viewModelScope.launch {
            settingsRepo.setAlbumInOthers(bucketId, inOthers)
            emitMessage(if (inOthers) "Moved to Others" else "Moved to Main Albums")
        }
    }

    fun resetAlbumGroupingDefaults() {
        viewModelScope.launch {
            settingsRepo.resetAlbumGroupingOverrides()
            emitMessage("Reset to smart album defaults")
        }
    }

    fun setAlbumHidden(bucketId: String, hidden: Boolean) {
        viewModelScope.launch {
            settingsRepo.setAlbumHidden(bucketId, hidden)
            emitMessage(if (hidden) "Album hidden inside Gallary only" else "Album unhidden")
        }
    }

    fun moveSelectedToTrash() {
        val uris = _selectedUris.value
        if (uris.isEmpty()) return
        moveUrisToTrash(uris)
        clearSelection()
    }

    fun moveUrisToTrash(uris: Set<String>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            settingsRepo.moveItemsToTrash(uris)
            qualityScanner?.pruneTrashedUris(uris)
            emitMessage("Moved ${uris.size} item(s) to Trash")
        }
    }

    fun moveItemToTrashFromViewer(item: MediaItem) {
        viewModelScope.launch {
            settingsRepo.moveItemsToTrash(listOf(item.uriString))
            qualityScanner?.pruneTrashedUris(setOf(item.uriString))
            val current = _destination.value
            if (current is GalleryDestination.Viewer) {
                val remaining = current.itemUris.filterNot { it == item.uriString }
                if (remaining.isEmpty()) navigateBack()
                else {
                    val oldIdx = current.itemUris.indexOf(item.uriString).coerceAtLeast(0)
                    val nextUri = remaining[oldIdx.coerceAtMost(remaining.lastIndex)]
                    _destination.value = current.copy(
                        initialItemUri = nextUri,
                        currentItemUri = nextUri,
                        itemUris = remaining,
                    )
                }
            }
            emitMessage("Moved to Trash")
        }
    }

    fun itemsForViewer(viewer: GalleryDestination.Viewer): List<MediaItem> {
        val lookup = _allMedia.value.associateBy { it.uriString }
        return viewer.itemUris.mapNotNull { lookup[it] }
    }

    fun restoreFromTrash(uris: Collection<String>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            settingsRepo.restoreItemsFromTrash(uris)
            clearSelection()
            emitMessage("Restored ${uris.size} item(s)")
        }
    }

    fun emptyTrash(
        onNeedsPermission: (android.content.IntentSender, List<String>, List<String>) -> Unit = { _, _, _ -> },
    ) {
        viewModelScope.launch {
            val currentSettings = settings.value
            val trashedUris = (currentSettings.galleryTrashEntries.keys +
                _allMedia.value.filter { it.isSystemTrashed }.map { it.uriString }).distinct()
            if (trashedUris.isEmpty()) {
                settingsRepo.clearTrashEntries()
                emitMessage("Recycle Bin is already empty")
                return@launch
            }
            when (val outcome = com.amoled.gallery.util.MediaTrashHelper.permanentlyDelete(app, trashedUris)) {
                is com.amoled.gallery.util.TrashDeleteOutcome.NeedsPermission -> {
                    if (outcome.alreadyGoneUris.isNotEmpty()) {
                        val goneSet = outcome.alreadyGoneUris.toSet()
                        _allMedia.value = _allMedia.value.filterNot { goneSet.contains(it.uriString) }
                        settingsRepo.restoreItemsFromTrash(outcome.alreadyGoneUris)
                        qualityScanner?.pruneTrashedUris(goneSet)
                    }
                    onNeedsPermission(outcome.intentSender, outcome.pendingUris, outcome.alreadyGoneUris)
                }
                is com.amoled.gallery.util.TrashDeleteOutcome.Deleted -> {
                    val removed = (outcome.deletedUris + outcome.alreadyGoneUris).toSet()
                    if (removed.isNotEmpty()) {
                        _allMedia.value = _allMedia.value.filterNot { removed.contains(it.uriString) }
                        qualityScanner?.pruneTrashedUris(removed)
                        if (outcome.failedUris.isEmpty()) {
                            settingsRepo.clearTrashEntries()
                        } else {
                            settingsRepo.restoreItemsFromTrash(removed)
                        }
                        refreshMediaDelta()
                    }
                    emitMessage(
                        com.amoled.gallery.util.MediaTrashHelper.computeTrashRemovalMessage(
                            deletedCount = outcome.deletedUris.size,
                            alreadyGoneCount = outcome.alreadyGoneUris.size,
                            failedCount = outcome.failedUris.size,
                        )
                    )
                }
            }
        }
    }

    fun completePendingEmptyTrash(deletedUris: List<String>, alreadyGoneUris: List<String>) {
        viewModelScope.launch {
            val removedSet = (deletedUris + alreadyGoneUris).toSet()
            if (removedSet.isNotEmpty()) {
                _allMedia.value = _allMedia.value.filterNot { removedSet.contains(it.uriString) }
                settingsRepo.restoreItemsFromTrash(removedSet)
                qualityScanner?.pruneTrashedUris(removedSet)
            }
            if (settings.value.galleryTrashEntries.isEmpty()) {
                settingsRepo.clearTrashEntries()
            }
            refreshMediaDelta()
            emitMessage(
                com.amoled.gallery.util.MediaTrashHelper.computeTrashRemovalMessage(
                    deletedCount = deletedUris.size,
                    alreadyGoneCount = alreadyGoneUris.size,
                    failedCount = 0,
                )
            )
        }
    }

    fun shareSelected() {
        val selectedKeys = _selectedUris.value
        val items = _allMedia.value.filter { selectedKeys.contains(it.uriString) }
        shareItems(items)
    }

    fun shareItems(items: List<MediaItem>, forceStripMetadata: Boolean? = null) {
        if (items.isEmpty()) return
        val currentSettings = settings.value
        viewModelScope.launch {
            val result = SecureShareHelper.launchShare(
                context = app,
                items = items,
                stripMetadata = forceStripMetadata ?: currentSettings.secureSharingEnabled,
                convertHeif = currentSettings.convertHeifToJpeg,
            )
            result.onFailure { err -> emitMessage("Share failed: ${err.message ?: "Unknown error"}") }
                .onSuccess { refreshCacheSize() }
        }
    }

    fun selectedMediaItems(): List<MediaItem> {
        val keys = _selectedUris.value
        return _allMedia.value.filter { keys.contains(it.uriString) }
    }

    fun batchRenameSelected(
        prefix: String,
        onNeedsPermission: (android.content.IntentSender, String, List<String>) -> Unit,
    ) {
        val items = selectedMediaItems()
        if (items.isEmpty()) return
        performBatchRename(items, prefix, onNeedsPermission)
    }

    fun retryBatchRename(
        uris: List<String>,
        prefix: String,
        onNeedsPermission: (android.content.IntentSender, String, List<String>) -> Unit,
    ) {
        val lookup = _allMedia.value.associateBy { it.uriString }
        val items = uris.mapNotNull { lookup[it] }
        if (items.isEmpty()) return
        performBatchRename(items, prefix, onNeedsPermission)
    }

    private fun performBatchRename(
        items: List<MediaItem>,
        prefix: String,
        onNeedsPermission: (android.content.IntentSender, String, List<String>) -> Unit,
    ) {
        viewModelScope.launch {
            when (val outcome = MediaRenameHelper.renameBatch(app, items, prefix)) {
                is BatchRenameOutcome.Renamed -> {
                    clearSelection()
                    refreshMediaDelta()
                    val msg = if (outcome.failedCount > 0) {
                        "Renamed ${outcome.count} item(s) (${outcome.failedCount} skipped)"
                    } else {
                        "Renamed ${outcome.count} item(s)"
                    }
                    emitMessage(msg)
                }
                is BatchRenameOutcome.NeedsPermission -> {
                    onNeedsPermission(outcome.intentSender, outcome.prefix, outcome.uris)
                }
            }
        }
    }

    fun addCustomCollection(name: String, keyword: String) {
        viewModelScope.launch {
            settingsRepo.addCustomCollection(name, keyword)
            emitMessage("Added collection \"$name\"")
        }
    }

    fun removeCustomCollection(collection: CustomCollection) {
        viewModelScope.launch {
            settingsRepo.removeCustomCollection(collection.id)
            emitMessage("Removed \"${collection.name}\"")
        }
    }

    fun setHiddenUnlocked(unlocked: Boolean) {
        _hiddenUnlocked.value = unlocked
        viewModelScope.launch { settingsRepo.setShowHiddenAlbums(unlocked) }
    }

    fun saveNewPin(pin: String) {
        val salt = VaultSecurityHelper.generateSalt()
        val hash = VaultSecurityHelper.hashPin(pin, salt)
        viewModelScope.launch {
            settingsRepo.saveVaultPin(hash, salt)
            emitMessage("Vault PIN saved")
        }
    }

    fun verifyPin(pin: String): Boolean {
        val current = settings.value
        return VaultSecurityHelper.verifyPin(pin, current.pinHash, current.pinSalt)
    }

    fun saveSketchCloudConfig(endpoint: String, apiKey: String) {
        val cleanEndpoint = com.amoled.gallery.phase2.ByokCloudClient.sanitizeEndpoint(endpoint)
        val cleanKey = com.amoled.gallery.phase2.ByokCloudClient.sanitizeApiKey(apiKey)
        viewModelScope.launch {
            settingsRepo.saveSketchCloudConfig(cleanEndpoint, cleanKey)
            emitMessage(
                if (com.amoled.gallery.phase2.ByokCloudClient.isConfigured(cleanEndpoint, cleanKey)) "Cloud AI (BYOK) saved"
                else "Cloud AI set to On-Device only"
            )
        }
    }

    fun setGooglePhotosBackup(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.setGooglePhotosBackup(enabled)
        if (enabled) emitMessage("Google Photos backup preference enabled")
    }

    fun setOnThisDay(enabled: Boolean) = viewModelScope.launch { settingsRepo.setOnThisDay(enabled) }
    fun setSecureSharing(enabled: Boolean) = viewModelScope.launch { settingsRepo.setSecureSharing(enabled) }
    fun setConvertHeif(enabled: Boolean) = viewModelScope.launch { settingsRepo.setConvertHeif(enabled) }

    fun setAutoGroupFacesP2(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.setAutoGroupFacesP2(enabled)
        if (enabled) {
            emitMessage("Auto-grouping faces enabled — indexing locally")
            triggerFaceScan(_allMedia.value, silent = true, forceReIndex = false)
        } else {
            cancelFaceScan()
            emitMessage("Background face indexing paused")
        }
    }

    fun scanFacesNow() {
        val items = _allMedia.value
        if (items.isEmpty()) { emitMessage("Load photos first to scan faces"); return }
        triggerFaceScan(items, silent = false, forceReIndex = false)
    }

    fun reIndexFacesNow() {
        val items = _allMedia.value
        if (items.isEmpty()) { emitMessage("Load photos first to re-index faces"); return }
        triggerFaceScan(items, silent = false, forceReIndex = true)
    }

    private fun triggerFaceScan(media: List<MediaItem>, silent: Boolean, forceReIndex: Boolean) {
        if (!faceEngine.isAvailable) return
        val currentSettings = settings.value
        val imageUris = media
            .filter { !it.isVideo && !SmartCollectionsEngine.isTrashed(it, currentSettings) }
            .filterNot { currentSettings.hiddenAlbumIds.contains(it.bucketId) && !currentSettings.showHiddenAlbums }
            .map { it.uri }
        if (imageUris.isEmpty()) return

        faceScanJob?.cancel()
        faceScanJob = viewModelScope.launch {
            if (!silent) {
                emitMessage(if (forceReIndex) "Re-indexing faces with identity alignment..." else "Scanning ${imageUris.size} photos...")
            }
            try {
                val result = if (forceReIndex) faceEngine.reIndexLibrary(imageUris) else faceEngine.scanLibrary(imageUris)
                if (!silent) {
                    when (result) {
                        is Phase2Result.Success -> emitMessage("Grouped into ${result.value.size} people cluster(s)")
                        is Phase2Result.Unavailable -> emitMessage(result.reason)
                        is Phase2Result.NotImplemented -> emitMessage(result.detail)
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!silent) emitMessage("Face scan error: ${e.message ?: "Unknown"}")
            }
        }
    }

    private fun cancelFaceScan() {
        faceScanJob?.cancel()
        faceScanJob = null
    }

    fun renameFaceCluster(clusterId: String, newName: String) {
        viewModelScope.launch {
            faceEngine.renameCluster(clusterId, newName)
            val currentDest = _destination.value
            if (currentDest is GalleryDestination.CollectionDetail && currentDest.faceClusterId == clusterId) {
                _destination.value = currentDest.copy(title = newName.trim())
            }
            emitMessage("Renamed to \"${newName.trim()}\"")
        }
    }

    fun mergeFaceClusters(sourceId: String, targetId: String) {
        viewModelScope.launch {
            val res = faceEngine.mergeClusters(sourceId, targetId)
            when (res) {
                is Phase2Result.Success -> emitMessage("Merged into \"${res.value.displayName}\"")
                is Phase2Result.Unavailable -> emitMessage(res.reason)
                is Phase2Result.NotImplemented -> emitMessage(res.detail)
            }
        }
    }

    fun moveItemBetweenPeople(sourceClusterId: String, targetClusterId: String?, item: MediaItem) {
        viewModelScope.launch {
            faceEngine.moveItemToCluster(sourceClusterId, targetClusterId, item.uri)
            emitMessage(if (targetClusterId == null) "Split into new person group" else "Moved photo to person")
        }
    }

    fun setFaceClusterHidden(clusterId: String, hidden: Boolean) {
        viewModelScope.launch {
            faceEngine.setClusterHidden(clusterId, hidden)
            emitMessage(if (hidden) "Person hidden from carousel" else "Person restored")
        }
    }

    fun toggleShowHiddenPeople() { _showHiddenPeople.value = !_showHiddenPeople.value }

    fun clearFaceClusters() {
        viewModelScope.launch {
            cancelFaceScan()
            faceEngine.clearClusters()
            emitMessage("Face index cleared")
        }
    }

    private fun ocrCandidates(): List<Uri> {
        val currentSettings = settings.value
        return _allMedia.value
            .filter { !it.isVideo && !SmartCollectionsEngine.isTrashed(it, currentSettings) }
            .filterNot { currentSettings.hiddenAlbumIds.contains(it.bucketId) && !currentSettings.showHiddenAlbums }
            .sortedByDescending { item ->
                val text = "${item.displayName} ${item.bucketName} ${item.relativePath}".lowercase()
                when {
                    text.contains("screenshot") -> 3
                    text.contains("receipt") || text.contains("invoice") || text.contains("doc") || text.contains("scan") -> 2
                    else -> 1
                }
            }
            .map { it.uri }
    }

    fun triggerAutoOcrIfNeeded() {
        val engine = ocrEngine ?: return
        if (ocrScanJob?.isActive == true) return
        val candidates = ocrCandidates()
        if (candidates.isEmpty()) return
        val currentIndex = ocrIndex.value
        val hasUnindexed = candidates.any { !currentIndex.containsKey(it.toString()) }
        if (!hasUnindexed) return
        ocrScanJob = viewModelScope.launch {
            try {
                engine.indexPhotos(candidates, maxBatch = 120)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Non-fatal silent background indexing
            }
        }
    }

    fun scanOcrNow() {
        val engine = ocrEngine ?: return
        val candidates = ocrCandidates()
        if (candidates.isEmpty()) { emitMessage("No photos to scan for text"); return }
        ocrScanJob?.cancel()
        ocrScanJob = viewModelScope.launch {
            emitMessage("Indexing text on-device (OCR)...")
            try {
                when (val res = engine.indexPhotos(candidates)) {
                    is Phase2Result.Success -> emitMessage("OCR indexed ${res.value} photo(s) with text")
                    is Phase2Result.Unavailable -> emitMessage(res.reason)
                    is Phase2Result.NotImplemented -> emitMessage(res.detail)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitMessage("OCR scan failed: ${e.message ?: "Unknown"}")
            }
        }
    }

    fun cancelOcrScan() {
        ocrScanJob?.cancel()
        ocrScanJob = null
        emitMessage("OCR indexing paused — progress saved")
    }

    fun clearOcrIndex() {
        viewModelScope.launch {
            ocrScanJob?.cancel()
            ocrEngine?.clearIndex()
            emitMessage("OCR text index cleared")
        }
    }

    fun scanCleanerNow() {
        val scanner = qualityScanner ?: return
        val currentSettings = settings.value
        val photos = _allMedia.value.filter {
            !it.isVideo && !SmartCollectionsEngine.isTrashed(it, currentSettings) &&
                (!currentSettings.hiddenAlbumIds.contains(it.bucketId) || currentSettings.showHiddenAlbums)
        }
        if (photos.isEmpty()) {
            emitMessage("No photos available to scan yet")
            return
        }
        cleanerScanJob?.cancel()
        cleanerScanJob = viewModelScope.launch {
            try {
                val report = scanner.scan(photos)
                emitMessage("Cleaner found ${report.duplicateGroups.size} dup group(s), ${report.blurryItems.size} blurry")
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitMessage("Cleaner scan failed: ${e.message ?: "Unknown"}")
            }
        }
    }

    fun cancelCleanerScan() {
        cleanerScanJob?.cancel()
        cleanerScanJob = null
    }

    fun setGridColumns(columns: Int) = viewModelScope.launch { settingsRepo.setGridColumns(columns) }
    fun setDefaultStartupTab(tab: StartupTab) = viewModelScope.launch { settingsRepo.setDefaultStartupTab(tab) }
    fun setCacheLimitGb(limitGb: Float) = viewModelScope.launch { settingsRepo.setCacheLimitGb(limitGb) }
    fun setTrashRetentionDays(days: Int) = viewModelScope.launch {
        settingsRepo.setTrashRetentionDays(days)
        emitMessage("Trash retention set to $days days")
    }
    fun setAudioBalance(balance: Float) = viewModelScope.launch {
        settingsRepo.setAudioBalance(balance.coerceIn(-1f, 1f))
    }
    fun setMonoAudioEnabled(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.setMonoAudioEnabled(enabled)
        emitMessage(if (enabled) "Mono audio enabled" else "Stereo audio enabled")
    }
    fun setAccentHex(hex: String) = viewModelScope.launch {
        val normalized = com.amoled.gallery.ui.theme.AccentPresets.normalizeHex(hex)
        settingsRepo.setAccentHex(normalized)
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val bytes = CacheManager.computeCacheBytes(app)
            _cacheSizeLabel.value = CacheManager.formatBytes(bytes)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val remaining = CacheManager.clearCache(app)
            _cacheSizeLabel.value = CacheManager.formatBytes(remaining)
            emitMessage("Cache cleared")
        }
    }

    fun itemsForDetail(detail: GalleryDestination.CollectionDetail): List<MediaItem> {
        val currentSettings = settings.value
        val all = _allMedia.value
        return when {
            detail.smartType != null -> SmartCollectionsEngine.itemsForSmartCollection(detail.smartType, all, currentSettings)
            detail.smartTag != null -> SmartCollectionsEngine.itemsForSmartTag(detail.smartTag, all, currentSettings, ocrIndex.value)
            detail.explicitItemUris != null -> {
                val lookup = all.associateBy { it.uriString }
                detail.explicitItemUris.mapNotNull { lookup[it] }
                    .filterNot { SmartCollectionsEngine.isTrashed(it, currentSettings) }
            }
            detail.customCollection != null -> SmartCollectionsEngine.itemsForCustomCollection(detail.customCollection, all, currentSettings)
            detail.faceClusterId != null -> {
                val uris = faceClusters.value
                    .firstOrNull { it.id == detail.faceClusterId }
                    ?.itemUris
                    ?.map { it.toString() }
                    ?.toSet()
                    .orEmpty()
                all.filter { uris.contains(it.uriString) && !SmartCollectionsEngine.isTrashed(it, currentSettings) }
            }
            detail.bucketId != null -> all.filter {
                it.bucketId == detail.bucketId && !SmartCollectionsEngine.isTrashed(it, currentSettings)
            }
            else -> emptyList()
        }
    }

    fun emitMessage(message: String) { _messages.tryEmit(message) }

    fun onMediaExported(newUri: Uri) {
        emitMessage("Saved copy to Gallary")
        refreshMediaDelta()
    }

    private data class MediaSnapshot(
        val allMedia: List<MediaItem>,
        val isLoading: Boolean,
        val hasPermission: Boolean,
        val settings: GallerySettings,
    )

    private data class NavSnapshot(
        val tab: StartupTab,
        val destination: GalleryDestination,
        val filter: MediaFilter,
        val searchOpen: Boolean,
        val searchFilters: SearchFilterState,
    )

    private data class InteractionSnapshot(
        val selectMode: Boolean,
        val selectedUris: Set<String>,
        val othersExpanded: Boolean,
        val hiddenUnlocked: Boolean,
        val cacheSizeLabel: String,
    )

    private data class AiSnapshot(
        val clusters: List<FaceCluster>,
        val faceProgress: FaceScanProgress,
        val showHiddenPeople: Boolean,
        val ocrMap: Map<String, String>,
        val ocrProgress: OcrScanProgress,
    )

    private class DerivedCacheKey(
        val mediaRef: List<MediaItem>,
        val settings: GallerySettings,
        val filter: MediaFilter,
        val searchFilters: SearchFilterState,
        val showHidden: Boolean,
        val ocrSize: Int,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DerivedCacheKey) return false
            return mediaRef === other.mediaRef &&
                settings == other.settings &&
                filter == other.filter &&
                searchFilters == other.searchFilters &&
                showHidden == other.showHidden &&
                ocrSize == other.ocrSize
        }

        override fun hashCode(): Int {
            var r = System.identityHashCode(mediaRef)
            r = 31 * r + settings.hashCode()
            r = 31 * r + filter.hashCode()
            r = 31 * r + searchFilters.hashCode()
            r = 31 * r + showHidden.hashCode()
            r = 31 * r + ocrSize
            return r
        }
    }

    private data class DerivedGalleryData(
        val filteredPhotos: List<MediaItem>,
        val dateGroups: List<MediaDateGroup>,
        val pinnedAlbums: List<AlbumFolder>,
        val mainAlbums: List<AlbumFolder>,
        val othersAlbums: List<AlbumFolder>,
        val hiddenAlbums: List<AlbumFolder>,
        val smartCollections: List<SmartCollectionSummary>,
        val smartTags: List<SmartTagSummary>,
        val eventHighlights: List<EventHighlight>,
        val onThisDayCount: Int,
    )

    private class DerivedMemoCache {
        @Volatile private var lastKey: DerivedCacheKey? = null
        @Volatile private var lastValue: DerivedGalleryData? = null

        @Synchronized
        fun getOrCompute(key: DerivedCacheKey, compute: () -> DerivedGalleryData): DerivedGalleryData {
            val cached = lastValue
            if (cached != null && key == lastKey) return cached
            val fresh = compute()
            lastKey = key
            lastValue = fresh
            return fresh
        }
    }
}

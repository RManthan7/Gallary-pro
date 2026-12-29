package com.amoled.gallery.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amoled.gallery.GalleryApp
import com.amoled.gallery.data.AlbumFolder
import com.amoled.gallery.data.CustomCollection
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.MediaDateGroup
import com.amoled.gallery.data.MediaFilter
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.MediaStoreRepository
import com.amoled.gallery.data.SmartCollectionSummary
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.phase2.FaceCluster
import com.amoled.gallery.phase2.FaceScanProgress
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.phase2.Phase2Result
import com.amoled.gallery.util.CacheManager
import com.amoled.gallery.util.SecureShareHelper
import com.amoled.gallery.util.VaultSecurityHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface GalleryDestination {
    data object Shell : GalleryDestination
    data class Viewer(
        val initialItemUri: String,
        val currentItemUri: String = initialItemUri,
        val itemUris: List<String> = listOf(initialItemUri),
    ) : GalleryDestination
    data class Editor(val item: MediaItem) : GalleryDestination
    data object Settings : GalleryDestination
    data class CollectionDetail(
        val title: String,
        val subtitle: String = "",
        val smartType: SmartCollectionType? = null,
        val customCollection: CustomCollection? = null,
        val bucketId: String? = null,
        val faceClusterId: String? = null,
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
    val onThisDayCount: Int = 0,

    // Phase 2 live state
    val faceClusters: List<FaceCluster> = emptyList(),
    val faceScanProgress: FaceScanProgress = FaceScanProgress(0, 0, isRunning = false),
)

class GalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as GalleryApp
    private val settingsRepo = app.settingsRepository
    private val mediaRepo = app.mediaStoreRepository
    private val faceEngine = Phase2Registry.faceGroupingEngine

    private val _allMedia = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _isLoading = MutableStateFlow(false)
    private val _hasPermission = MutableStateFlow(false)
    private val _activeTab = MutableStateFlow(StartupTab.PHOTOS)
    private val _startupTabInitialized = MutableStateFlow(false)
    private val _destination = MutableStateFlow<GalleryDestination>(GalleryDestination.Shell)
    private val backStack = ArrayDeque<GalleryDestination>()

    private val _filter = MutableStateFlow(MediaFilter.ALL)
    private val _searchOpen = MutableStateFlow(false)
    private val _searchQuery = MutableStateFlow("")
    private val _selectMode = MutableStateFlow(false)
    private val _selectedUris = MutableStateFlow<Set<String>>(emptySet())
    private val _othersExpanded = MutableStateFlow(true)
    private val _hiddenUnlocked = MutableStateFlow(false)
    private val _cacheSizeLabel = MutableStateFlow("0.0 MB")

    private var faceScanJob: Job? = null

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    val settings: StateFlow<GallerySettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, GallerySettings())

    private val faceClusters: StateFlow<List<FaceCluster>> = faceEngine.observeClusters()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val faceScanProgress: StateFlow<FaceScanProgress> = faceEngine.observeScanProgress()
        .stateIn(viewModelScope, SharingStarted.Eagerly, FaceScanProgress(0, 0, isRunning = false))

    private val navState = combine(
        _activeTab,
        _destination,
        _filter,
        _searchOpen,
        _searchQuery,
    ) { tab, dest, filter, searchOpen, query ->
        NavSnapshot(tab, dest, filter, searchOpen, query)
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

    private val faceState = combine(faceClusters, faceScanProgress) { clusters, progress ->
        clusters to progress
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        _allMedia,
        _isLoading,
        _hasPermission,
        settings,
        combine(
            combine(navState, interactionState) { n, i -> n to i },
            faceState,
        ) { ni, f -> ni to f },
    ) { allMedia, isLoading, hasPermission, currentSettings, (ni, faces) ->
        val (nav, interaction) = ni
        val (clusters, progress) = faces

        val showHidden = currentSettings.showHiddenAlbums && interaction.hiddenUnlocked
        val visibleMedia = allMedia.filter { item ->
            !SmartCollectionsEngine.isTrashed(item, currentSettings) &&
                (!currentSettings.hiddenAlbumIds.contains(item.bucketId) || showHidden)
        }

        val query = nav.searchQuery.trim().lowercase()
        val matchesQuery: (MediaItem) -> Boolean = { item ->
            query.isEmpty() ||
                item.displayName.lowercase().contains(query) ||
                item.bucketName.lowercase().contains(query) ||
                item.mimeType.lowercase().contains(query) ||
                item.badgeLabel.lowercase().contains(query)
        }

        val filteredPhotos = visibleMedia.filter { item ->
            (nav.filter == MediaFilter.ALL || item.isCameraItem) && matchesQuery(item)
        }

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
            .filter { album ->
                query.isEmpty() || album.name.lowercase().contains(query)
            }
            .sortedByDescending { it.latestDateSec }

        val nonHiddenAlbums = groupedAlbums.filterNot { it.isHidden }
        val hiddenAlbums = if (showHidden) groupedAlbums.filter { it.isHidden } else emptyList()

        GalleryUiState(
            isLoading = isLoading,
            hasMediaPermission = hasPermission,
            settings = currentSettings,
            activeTab = nav.tab,
            destination = nav.destination,
            filter = nav.filter,
            searchOpen = nav.searchOpen,
            searchQuery = nav.searchQuery,
            selectMode = interaction.selectMode,
            selectedUris = interaction.selectedUris,
            othersDrawerExpanded = interaction.othersExpanded,
            hiddenUnlockedThisSession = interaction.hiddenUnlocked,
            cacheSizeLabel = interaction.cacheSizeLabel,
            allMedia = allMedia,
            filteredPhotos = filteredPhotos,
            photoDateGroups = MediaStoreRepository.groupByDate(filteredPhotos),
            pinnedAlbums = nonHiddenAlbums.filter { it.isPinned },
            regularAlbums = nonHiddenAlbums.filter { !it.isPinned && !it.isInOthers },
            othersAlbums = nonHiddenAlbums.filter { !it.isPinned && it.isInOthers },
            hiddenAlbums = hiddenAlbums,
            smartCollections = SmartCollectionsEngine.summarizeAll(allMedia, currentSettings),
            onThisDayCount = SmartCollectionsEngine.onThisDayItems(allMedia, currentSettings).size,
            faceClusters = clusters,
            faceScanProgress = progress,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUiState())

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
            }
        }
        refreshCacheSize()
    }

    fun onPermissionResult(granted: Boolean) {
        _hasPermission.value = granted
        if (granted) refreshMedia()
    }

    fun refreshMedia() {
        viewModelScope.launch {
            _isLoading.value = true
            val loaded = mediaRepo.loadAllMedia()
            _allMedia.value = loaded
            _isLoading.value = false
            if (settings.value.autoGroupFacesAndHdP2) {
                triggerFaceScan(loaded, silent = true)
            }
        }
    }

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
    }

    fun openSettings() {
        pushDestination(GalleryDestination.Settings)
    }

    fun openEditor(item: MediaItem) {
        clearSelection()
        pushDestination(GalleryDestination.Editor(item))
    }

    fun openViewer(item: MediaItem, contextItems: List<MediaItem>) {
        val uris = if (contextItems.isNotEmpty()) {
            contextItems.map { it.uriString }
        } else {
            listOf(item.uriString)
        }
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
        pushDestination(
            GalleryDestination.CollectionDetail(
                title = type.title,
                subtitle = if (type == SmartCollectionType.TRASH) "Auto-clears after 30 days" else "Smart Collection",
                smartType = type,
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
        _destination.value = if (backStack.isNotEmpty()) {
            backStack.removeLast()
        } else {
            GalleryDestination.Shell
        }
    }

    /**
     * Exact system/gesture Back priority stack:
     * 1. In Editor with unsaved edits -> confirm discard
     * 2. In Editor -> return to Viewer (or previous screen in backStack)
     * 3. In Viewer / Settings -> return to previous screen/tab in backStack
     * 4. In CollectionDetail -> close Search, exit Multi-select, else pop backStack
     * 5. On Shell -> close Search, exit Multi-select, switch Albums/Memories -> Photos,
     *    or request double-back exit confirmation when already on root Photos tab.
     */
    fun handleSystemBack(hasEditorUnsavedChanges: Boolean): BackOutcome {
        return when (_destination.value) {
            is GalleryDestination.Editor -> {
                if (hasEditorUnsavedChanges) {
                    BackOutcome.ConfirmDiscardEditor
                } else {
                    navigateBack()
                    BackOutcome.Handled
                }
            }

            is GalleryDestination.Viewer,
            is GalleryDestination.Settings -> {
                navigateBack()
                BackOutcome.Handled
            }

            is GalleryDestination.CollectionDetail -> {
                when {
                    _searchOpen.value -> {
                        closeSearch()
                        BackOutcome.Handled
                    }
                    _selectMode.value -> {
                        clearSelection()
                        BackOutcome.Handled
                    }
                    else -> {
                        navigateBack()
                        BackOutcome.Handled
                    }
                }
            }

            GalleryDestination.Shell -> {
                when {
                    _searchOpen.value -> {
                        closeSearch()
                        BackOutcome.Handled
                    }
                    _selectMode.value -> {
                        clearSelection()
                        BackOutcome.Handled
                    }
                    _activeTab.value != StartupTab.PHOTOS -> {
                        _activeTab.value = StartupTab.PHOTOS
                        BackOutcome.Handled
                    }
                    else -> BackOutcome.RequestExitConfirmation
                }
            }
        }
    }

    fun setFilter(filter: MediaFilter) {
        _filter.value = filter
    }

    fun toggleSearch() {
        val next = !_searchOpen.value
        _searchOpen.value = next
        if (!next) _searchQuery.value = ""
    }

    fun closeSearch() {
        _searchOpen.value = false
        _searchQuery.value = ""
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleSelectMode() {
        val next = !_selectMode.value
        _selectMode.value = next
        if (!next) _selectedUris.value = emptySet()
    }

    fun onTileTapped(item: MediaItem, contextItems: List<MediaItem> = uiState.value.filteredPhotos) {
        if (_selectMode.value) {
            toggleItemSelection(item)
        } else {
            openViewer(item, contextItems)
        }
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

    fun toggleOthersDrawer() {
        _othersExpanded.value = !_othersExpanded.value
    }

    fun toggleAlbumPinned(bucketId: String) {
        viewModelScope.launch { settingsRepo.toggleAlbumPinned(bucketId) }
    }

    fun setAlbumInOthers(bucketId: String, inOthers: Boolean) {
        viewModelScope.launch { settingsRepo.setAlbumInOthers(bucketId, inOthers) }
    }

    fun setAlbumHidden(bucketId: String, hidden: Boolean) {
        viewModelScope.launch {
            settingsRepo.setAlbumHidden(bucketId, hidden)
            emitMessage(if (hidden) "Album hidden inside gallery only" else "Album unhidden")
        }
    }

    fun moveSelectedToTrash() {
        val uris = _selectedUris.value
        if (uris.isEmpty()) return
        viewModelScope.launch {
            settingsRepo.moveItemsToTrash(uris)
            clearSelection()
            emitMessage("Moved ${uris.size} item(s) to Trash")
        }
    }

    fun moveItemToTrashFromViewer(item: MediaItem) {
        viewModelScope.launch {
            settingsRepo.moveItemsToTrash(listOf(item.uriString))
            val current = _destination.value
            if (current is GalleryDestination.Viewer) {
                val remaining = current.itemUris.filterNot { it == item.uriString }
                if (remaining.isEmpty()) {
                    navigateBack()
                } else {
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

    fun emptyTrash() {
        viewModelScope.launch {
            settingsRepo.clearTrashEntries()
            emitMessage("Gallery Trash cleared")
        }
    }

    fun shareSelected() {
        val selectedKeys = _selectedUris.value
        val items = _allMedia.value.filter { selectedKeys.contains(it.uriString) }
        shareItems(items)
    }

    fun shareItems(items: List<MediaItem>) {
        if (items.isEmpty()) return
        val currentSettings = settings.value
        viewModelScope.launch {
            val result = SecureShareHelper.launchShare(
                context = app,
                items = items,
                stripMetadata = currentSettings.secureSharingEnabled,
                convertHeif = currentSettings.convertHeifToJpeg,
            )
            result.onFailure { err ->
                emitMessage("Share failed: ${err.message ?: "Unknown error"}")
            }.onSuccess {
                refreshCacheSize()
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
        viewModelScope.launch {
            settingsRepo.setShowHiddenAlbums(unlocked)
        }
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

    fun setGooglePhotosBackup(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.setGooglePhotosBackup(enabled)
        if (enabled) emitMessage("Google Photos backup preference enabled (connect via Google Photos app)")
    }

    fun setOnThisDay(enabled: Boolean) = viewModelScope.launch { settingsRepo.setOnThisDay(enabled) }
    fun setSecureSharing(enabled: Boolean) = viewModelScope.launch { settingsRepo.setSecureSharing(enabled) }
    fun setConvertHeif(enabled: Boolean) = viewModelScope.launch { settingsRepo.setConvertHeif(enabled) }

    fun setAutoGroupFacesP2(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.setAutoGroupFacesP2(enabled)
        if (enabled) {
            emitMessage("Auto-grouping faces enabled — indexing photos locally")
            triggerFaceScan(_allMedia.value, silent = true)
        } else {
            cancelFaceScan()
            emitMessage("Background face indexing paused")
        }
    }

    fun scanFacesNow() {
        val items = _allMedia.value
        if (items.isEmpty()) {
            emitMessage("Load photos first to scan faces")
            return
        }
        triggerFaceScan(items, silent = false)
    }

    private fun triggerFaceScan(media: List<MediaItem>, silent: Boolean) {
        if (!faceEngine.isAvailable) return
        val currentSettings = settings.value
        val imageUris = media
            .filter { !it.isVideo && !SmartCollectionsEngine.isTrashed(it, currentSettings) }
            .filterNot { currentSettings.hiddenAlbumIds.contains(it.bucketId) && !currentSettings.showHiddenAlbums }
            .map { it.uri }
        if (imageUris.isEmpty()) return

        faceScanJob?.cancel()
        faceScanJob = viewModelScope.launch {
            if (!silent) emitMessage("Scanning ${imageUris.size} photos on-device...")
            val result = faceEngine.scanLibrary(imageUris)
            if (!silent) {
                when (result) {
                    is Phase2Result.Success -> emitMessage("Found ${result.value.size} people group(s)")
                    is Phase2Result.Unavailable -> emitMessage(result.reason)
                    is Phase2Result.NotImplemented -> emitMessage(result.detail)
                }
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

    fun clearFaceClusters() {
        viewModelScope.launch {
            cancelFaceScan()
            faceEngine.clearClusters()
            emitMessage("Face index cleared")
        }
    }

    fun setGridColumns(columns: Int) = viewModelScope.launch { settingsRepo.setGridColumns(columns) }
    fun setDefaultStartupTab(tab: StartupTab) = viewModelScope.launch { settingsRepo.setDefaultStartupTab(tab) }
    fun setCacheLimitGb(limitGb: Float) = viewModelScope.launch { settingsRepo.setCacheLimitGb(limitGb) }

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

    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun onMediaExported(newUri: Uri) {
        emitMessage("Saved copy to gallery")
        refreshMedia()
    }

    private data class NavSnapshot(
        val tab: StartupTab,
        val destination: GalleryDestination,
        val filter: MediaFilter,
        val searchOpen: Boolean,
        val searchQuery: String,
    )

    private data class InteractionSnapshot(
        val selectMode: Boolean,
        val selectedUris: Set<String>,
        val othersExpanded: Boolean,
        val hiddenUnlocked: Boolean,
        val cacheSizeLabel: String,
    )
}

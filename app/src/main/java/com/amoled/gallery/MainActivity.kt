package com.amoled.gallery

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.phase2.DocumentScanResult
import com.amoled.gallery.phase2.DocumentScannerHelper
import com.amoled.gallery.ui.BackOutcome
import com.amoled.gallery.ui.GalleryDestination
import com.amoled.gallery.ui.GalleryViewModel
import com.amoled.gallery.ui.components.BatchRenameDialog
import com.amoled.gallery.ui.components.FloatingBottomNav
import com.amoled.gallery.ui.components.GalleryShellHeader
import com.amoled.gallery.ui.components.MultiSelectActionBar
import com.amoled.gallery.ui.components.VaultPinDialog
import com.amoled.gallery.ui.editor.DocumentScanDialog
import com.amoled.gallery.ui.editor.EditorScreen
import com.amoled.gallery.ui.screens.AlbumsScreen
import com.amoled.gallery.ui.screens.CleanerScreen
import com.amoled.gallery.ui.screens.CollectionDetailScreen
import com.amoled.gallery.ui.screens.MediaViewerScreen
import com.amoled.gallery.ui.screens.MemoriesScreen
import com.amoled.gallery.ui.screens.OcrSearchScreen
import com.amoled.gallery.ui.screens.PhotosScreen
import com.amoled.gallery.ui.screens.SettingsScreen
import com.amoled.gallery.ui.theme.AmoledGalleryTheme
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.util.DocScanHelper
import com.amoled.gallery.util.VaultSecurityHelper
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: GalleryViewModel = viewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            AmoledGalleryTheme(accentHex = state.settings.accentHex) {
                GalleryRoot(activity = this, vm = vm)
            }
        }
    }
}

@Composable
private fun GalleryRoot(
    activity: FragmentActivity,
    vm: GalleryViewModel,
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showVerifyPinDialog by remember { mutableStateOf(false) }
    var showSetupPinDialog by remember { mutableStateOf(false) }
    var showDiscardEditorDialog by remember { mutableStateOf(false) }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var pendingRenamePrefix by remember { mutableStateOf<String?>(null) }
    var pendingRenameUris by remember { mutableStateOf<List<String>>(emptyList()) }
    var editorHasUnsavedChanges by remember { mutableStateOf(false) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    val renamePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        val prefix = pendingRenamePrefix
        val uris = pendingRenameUris
        pendingRenamePrefix = null
        pendingRenameUris = emptyList()
        if (res.resultCode == Activity.RESULT_OK && prefix != null && uris.isNotEmpty()) {
            vm.retryBatchRename(uris, prefix) { _, _, _ ->
                vm.emitMessage("Rename permission denied")
            }
        } else {
            vm.emitMessage("Batch rename cancelled")
        }
    }

    var pendingTrashDeleteUris by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingTrashAlreadyGoneUris by remember { mutableStateOf<List<String>>(emptyList()) }

    val deletePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        val pending = pendingTrashDeleteUris
        val alreadyGone = pendingTrashAlreadyGoneUris
        pendingTrashDeleteUris = emptyList()
        pendingTrashAlreadyGoneUris = emptyList()
        if (res.resultCode == Activity.RESULT_OK) {
            vm.completePendingEmptyTrash(deletedUris = pending, alreadyGoneUris = alreadyGone)
        } else {
            vm.emitMessage("Empty Recycle Bin cancelled")
        }
    }

    val uiScope = rememberCoroutineScope()
    var cameraDocTempUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var cameraDocScanResult by remember { mutableStateOf<DocumentScanResult?>(null) }

    val fallbackCameraDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = cameraDocTempUri
        cameraDocTempUri = null
        if (saved && uri != null) {
            uiScope.launch {
                vm.emitMessage("Detecting document edges & deskewing...")
                runCatching {
                    DocumentScannerHelper.scanDocument(context, uri)
                }.onSuccess { result ->
                    cameraDocScanResult = result
                }.onFailure { err ->
                    vm.emitMessage("Doc scan failed: ${err.message ?: "Error"}")
                }
            }
        }
    }

    val mlKitDocScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            val pages = scanResult?.pages.orEmpty()
            if (pages.isNotEmpty()) {
                uiScope.launch {
                    var savedCount = 0
                    for (page in pages) {
                        val dest = DocScanHelper.saveScannedUriToGallery(context, page.imageUri)
                        if (dest != null) savedCount++
                    }
                    if (savedCount > 0) {
                        vm.refreshMediaDelta()
                        vm.emitMessage("Saved $savedCount scanned page(s) to Gallary/Scans")
                    } else {
                        vm.emitMessage("Could not save scanned pages")
                    }
                }
            }
        }
    }

    fun launchDocScanner() {
        val client = DocScanHelper.buildScannerClient()
        client.getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                mlKitDocScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                // Fallback to system camera + in-app 4-corner deskew/Magic Color/B&W Crisp pipeline
                runCatching {
                    val tempUri = DocScanHelper.createTempCameraUri(context)
                    cameraDocTempUri = tempUri
                    fallbackCameraDocLauncher.launch(tempUri)
                }.onFailure { err ->
                    vm.emitMessage("Camera unavailable: ${err.message ?: "Error"}")
                }
            }
    }

    fun handleBackAction() {
        when {
            showBatchRenameDialog -> showBatchRenameDialog = false
            showVerifyPinDialog -> showVerifyPinDialog = false
            showSetupPinDialog -> showSetupPinDialog = false
            showDiscardEditorDialog -> showDiscardEditorDialog = false
            else -> when (vm.handleSystemBack(hasEditorUnsavedChanges = editorHasUnsavedChanges)) {
                BackOutcome.Handled -> {
                    if (state.destination is GalleryDestination.Editor) {
                        editorHasUnsavedChanges = false
                    }
                }
                BackOutcome.ConfirmDiscardEditor -> {
                    showDiscardEditorDialog = true
                }
                BackOutcome.RequestExitConfirmation -> {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastBackPressMs < 2000L) {
                        activity.finish()
                    } else {
                        lastBackPressMs = now
                        Toast.makeText(context, "Press back again to exit", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    BackHandler(enabled = true) {
        handleBackAction()
    }

    val requiredPermissions = remember {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        vm.onPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        val alreadyGranted = requiredPermissions.any { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
        if (alreadyGranted) {
            vm.onPermissionResult(true)
        }
    }

    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun requestUnlockHidden() {
        if (VaultSecurityHelper.canUseBiometrics(context)) {
            VaultSecurityHelper.showBiometricPrompt(
                activity = activity,
                onSuccess = { vm.setHiddenUnlocked(true) },
                onFallbackToPin = {
                    if (state.settings.hasPinConfigured) showVerifyPinDialog = true
                    else showSetupPinDialog = true
                },
                onError = { err ->
                    vm.emitMessage(err)
                    if (state.settings.hasPinConfigured) showVerifyPinDialog = true
                },
            )
        } else if (state.settings.hasPinConfigured) {
            showVerifyPinDialog = true
        } else {
            showSetupPinDialog = true
        }
    }

    val isViewerDest = state.destination is GalleryDestination.Viewer
    Scaffold(
        containerColor = if (isViewerDest) AmoledPalette.Scrim else AmoledPalette.Surface,
        contentWindowInsets = if (isViewerDest) {
            androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
        } else {
            androidx.compose.material3.ScaffoldDefaults.contentWindowInsets
        },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = AmoledPalette.SurfaceContainerHigh,
                    contentColor = AmoledPalette.OnSurface,
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = if (isViewerDest) {
                Modifier
                    .fillMaxSize()
                    .background(AmoledPalette.Scrim)
            } else {
                Modifier
                    .fillMaxSize()
                    .background(AmoledPalette.Surface)
                    .padding(innerPadding)
            },
        ) {
            AnimatedContent(
                targetState = state.destination,
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(initialScale = 0.98f, animationSpec = tween(180))) togetherWith
                        fadeOut(tween(130))
                },
                label = "gallary_dest_transition",
            ) { dest ->
            when (dest) {
                is GalleryDestination.Viewer -> {
                    val viewerItems = remember(dest.itemUris, state.allMedia) {
                        vm.itemsForViewer(dest)
                    }
                    MediaViewerScreen(
                        items = viewerItems,
                        initialItemUri = dest.currentItemUri,
                        audioBalance = state.settings.audioBalance,
                        monoAudioEnabled = state.settings.monoAudioEnabled,
                        onAudioBalanceChange = vm::setAudioBalance,
                        onMonoToggle = vm::setMonoAudioEnabled,
                        onEnterPip = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                runCatching {
                                    val params = android.app.PictureInPictureParams.Builder()
                                        .setAspectRatio(android.util.Rational(16, 9))
                                        .build()
                                    activity.enterPictureInPictureMode(params)
                                }.onFailure {
                                    vm.emitMessage("PiP not available on this device")
                                }
                            } else {
                                vm.emitMessage("Picture-in-Picture requires Android 8.0+")
                            }
                        },
                        onBack = ::handleBackAction,
                        onEdit = { item, tool -> vm.openEditor(item, tool) },
                        onShare = { item, strip -> vm.shareItems(listOf(item), forceStripMetadata = strip) },
                        onDelete = { item -> vm.moveItemToTrashFromViewer(item) },
                        onFrameCaptured = { vm.refreshMediaDelta() },
                        onNotify = vm::emitMessage,
                        onCurrentItemChanged = vm::updateViewerCurrentItem,
                    )
                }

                is GalleryDestination.Editor -> {
                    val liveSettings by vm.settings.collectAsStateWithLifecycle()
                    EditorScreen(
                        item = dest.item,
                        convertHeifToJpeg = liveSettings.convertHeifToJpeg,
                        initialTool = dest.initialTool,
                        ocrText = vm.ocrTextFor(dest.item.uriString),
                        sketchCloudEndpoint = liveSettings.sketchCloudEndpoint,
                        sketchCloudApiKey = liveSettings.sketchCloudApiKey,
                        onRequestBack = ::handleBackAction,
                        onUnsavedChangesChanged = { editorHasUnsavedChanges = it },
                        onSaved = { uri ->
                            editorHasUnsavedChanges = false
                            vm.onMediaExported(uri)
                            vm.navigateBack()
                        },
                        onShare = { vm.shareItems(listOf(it)) },
                        onNotify = vm::emitMessage,
                    )
                }

                is GalleryDestination.Cleaner -> {
                    CleanerScreen(
                        report = state.cleanerReport,
                        progress = state.cleanerProgress,
                        onBack = ::handleBackAction,
                        onScan = vm::scanCleanerNow,
                        onCancelScan = vm::cancelCleanerScan,
                        onPreviewItem = { item, group -> vm.openViewer(item, group) },
                        onMoveToTrash = vm::moveUrisToTrash,
                    )
                }

                is GalleryDestination.OcrSearch -> {
                    val liveOcrMap by vm.ocrIndexMap.collectAsStateWithLifecycle()
                    OcrSearchScreen(
                        allMedia = state.allMedia,
                        settings = state.settings,
                        ocrMap = liveOcrMap,
                        ocrProgress = state.ocrProgress,
                        smartTags = state.smartTags,
                        onBack = ::handleBackAction,
                        onReIndex = vm::scanOcrNow,
                        onCancelScan = vm::cancelOcrScan,
                        onOpenTag = vm::openSmartTag,
                        onTapItem = { item, list -> vm.openViewer(item, list) },
                    )
                }

                is GalleryDestination.Settings -> {
                    SettingsScreen(
                        settings = state.settings,
                        cacheSizeLabel = state.cacheSizeLabel,
                        faceClusterCount = state.faceClusters.size,
                        faceScanProgress = state.faceScanProgress,
                        ocrIndexedCount = state.ocrIndexedCount,
                        ocrProgress = state.ocrProgress,
                        cleanerFlaggedCount = state.cleanerReport.totalFlaggedCount,
                        onBack = ::handleBackAction,
                        onAccentHexChange = vm::setAccentHex,
                        onAudioBalanceChange = vm::setAudioBalance,
                        onMonoAudioChange = vm::setMonoAudioEnabled,
                        onGooglePhotosBackupChange = vm::setGooglePhotosBackup,
                        onOnThisDayChange = vm::setOnThisDay,
                        onToggleViewHiddenAlbums = { enable ->
                            if (enable) requestUnlockHidden()
                            else vm.setHiddenUnlocked(false)
                        },
                        onConfigureVaultPin = { showSetupPinDialog = true },
                        onSecureSharingChange = vm::setSecureSharing,
                        onConvertHeifChange = vm::setConvertHeif,
                        onAutoGroupFacesP2Change = vm::setAutoGroupFacesP2,
                        onScanFacesNow = vm::scanFacesNow,
                        onReIndexFacesNow = vm::reIndexFacesNow,
                        onClearFaceIndex = vm::clearFaceClusters,
                        onScanOcrNow = vm::scanOcrNow,
                        onCancelOcrScan = vm::cancelOcrScan,
                        onClearOcrIndex = vm::clearOcrIndex,
                        onOpenCleaner = vm::openCleaner,
                        onSaveSketchCloudConfig = vm::saveSketchCloudConfig,
                        onGridColumnsChange = vm::setGridColumns,
                        onDefaultStartupTabChange = vm::setDefaultStartupTab,
                        onCacheLimitChange = vm::setCacheLimitGb,
                        onTrashRetentionDaysChange = vm::setTrashRetentionDays,
                        onClearCache = vm::clearCache,
                    )
                }

                is GalleryDestination.CollectionDetail -> {
                    val detailItems = remember(dest, state.allMedia, state.settings, state.faceClusters, state.ocrIndexedCount) {
                        vm.itemsForDetail(dest)
                    }
                    CollectionDetailScreen(
                        detail = dest,
                        items = detailItems,
                        gridColumns = state.settings.gridColumns,
                        selectedUris = state.selectedUris,
                        selectMode = state.selectMode,
                        allPeopleClusters = state.faceClusters,
                        trashRetentionDays = state.settings.trashRetentionDays,
                        onBack = ::handleBackAction,
                        onTapItem = { item -> vm.onTileTapped(item, detailItems) },
                        onLongPressItem = vm::onTileLongPressed,
                        onMoveItemFromPerson = vm::moveItemBetweenPeople,
                        onRestoreAll = { vm.restoreFromTrash(detailItems.map { it.uriString }) },
                        onEmptyTrash = {
                            vm.emptyTrash { sender, pending, alreadyGone ->
                                pendingTrashDeleteUris = pending
                                pendingTrashAlreadyGoneUris = alreadyGone
                                deletePermissionLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            }
                        },
                    )
                }

                is GalleryDestination.Shell -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        GalleryShellHeader(
                            title = when (state.activeTab) {
                                StartupTab.PHOTOS -> "Gallary"
                                StartupTab.ALBUMS -> "Albums"
                                StartupTab.MEMORIES -> "Memories"
                            },
                            searchOpen = state.searchOpen,
                            searchQuery = state.searchQuery,
                            searchFilters = state.searchFilters,
                            searchResultCount = state.filteredPhotos.size,
                            activeAlbumFilterName = state.activeAlbumFilterName,
                            selectMode = state.selectMode,
                            onToggleSearch = vm::toggleSearch,
                            onSearchQueryChange = vm::updateSearchQuery,
                            onSearchMediaTypeChange = vm::setSearchMediaType,
                            onSearchDateRangeChange = vm::setSearchDateRange,
                            onClearAlbumFilter = { vm.setSearchBucketId(null) },
                            onClearSearchFilters = vm::clearSearchFilters,
                            onToggleSelectMode = vm::toggleSelectMode,
                            onOpenSettings = vm::openSettings,
                            onOpenDocScanner = ::launchDocScanner,
                            ocrIndexedCount = state.ocrIndexedCount,
                            ocrScanning = state.ocrProgress.isRunning,
                            onScanOcr = vm::scanOcrNow,
                        )

                        when (state.activeTab) {
                            StartupTab.PHOTOS -> PhotosScreen(
                                state = state,
                                initialScrollIndex = vm.photosScrollIndex,
                                initialScrollOffset = vm.photosScrollOffset,
                                onSaveScrollPosition = vm::savePhotosScrollPosition,
                                onSelectFilter = vm::setFilter,
                                onRequestPermission = { permissionLauncher.launch(requiredPermissions) },
                                onTapItem = { item -> vm.onTileTapped(item, state.filteredPhotos) },
                                onLongPressItem = vm::onTileLongPressed,
                                modifier = Modifier.weight(1f),
                            )

                            StartupTab.ALBUMS -> AlbumsScreen(
                                state = state,
                                onOpenAlbum = vm::openAlbumDetail,
                                onTogglePinned = vm::toggleAlbumPinned,
                                onSetInOthers = vm::setAlbumInOthers,
                                onResetAlbumDefaults = vm::resetAlbumGroupingDefaults,
                                onSetHidden = vm::setAlbumHidden,
                                onToggleOthersDrawer = vm::toggleOthersDrawer,
                                onRequestUnlockHidden = ::requestUnlockHidden,
                                onLockHidden = { vm.setHiddenUnlocked(false) },
                                modifier = Modifier.weight(1f),
                            )

                            StartupTab.MEMORIES -> MemoriesScreen(
                                state = state,
                                onOpenSmartCollection = vm::openSmartCollection,
                                onOpenSmartTag = vm::openSmartTag,
                                onOpenEventHighlight = vm::openEventHighlight,
                                onOpenCustomCollection = vm::openCustomCollection,
                                onOpenFaceCluster = vm::openFaceCluster,
                                onOpenCleaner = vm::openCleaner,
                                onOpenOcrSearch = vm::openOcrSearch,
                                onScanOcr = vm::scanOcrNow,
                                onScanFaces = vm::scanFacesNow,
                                onReIndexFaces = vm::reIndexFacesNow,
                                onRenameFaceCluster = vm::renameFaceCluster,
                                onMergeFaceClusters = vm::mergeFaceClusters,
                                onSetFaceClusterHidden = vm::setFaceClusterHidden,
                                onToggleShowHiddenPeople = vm::toggleShowHiddenPeople,
                                onAddCustomCollection = vm::addCustomCollection,
                                onRemoveCustomCollection = vm::removeCustomCollection,
                                onNotify = vm::emitMessage,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (state.selectMode) {
                        val singleSelected = state.selectedUris.singleOrNull()?.let { uriStr ->
                            state.allMedia.firstOrNull { it.uriString == uriStr }
                        }
                        MultiSelectActionBar(
                            selectedCount = state.selectedUris.size,
                            canEditSingle = singleSelected != null,
                            onSelectAll = { vm.selectAll(state.filteredPhotos) },
                            onRename = { showBatchRenameDialog = true },
                            onShare = vm::shareSelected,
                            onEdit = { singleSelected?.let { vm.openEditor(it) } },
                            onTrash = vm::moveSelectedToTrash,
                            onClear = vm::clearSelection,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    } else {
                        FloatingBottomNav(
                            activeTab = state.activeTab,
                            onSelectTab = vm::switchTab,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                    }
                }
            }
            }
        }
    }

    if (showBatchRenameDialog) {
        val selectedItems = remember(state.selectedUris, state.allMedia) { vm.selectedMediaItems() }
        BatchRenameDialog(
            items = selectedItems,
            onDismiss = { showBatchRenameDialog = false },
            onConfirm = { prefix ->
                showBatchRenameDialog = false
                vm.batchRenameSelected(prefix) { sender, retryPrefix, uris ->
                    pendingRenamePrefix = retryPrefix
                    pendingRenameUris = uris
                    renamePermissionLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }
            },
        )
    }

    if (showDiscardEditorDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardEditorDialog = false },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Discard unsaved edits?", color = AmoledPalette.OnSurface) },
            text = {
                Text(
                    "You have unsaved changes in the editor. Leave without saving?",
                    color = AmoledPalette.OnSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardEditorDialog = false
                        editorHasUnsavedChanges = false
                        vm.navigateBack()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmoledPalette.Error,
                        contentColor = AmoledPalette.OnError,
                    ),
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardEditorDialog = false }) {
                    Text("Keep Editing", color = AmoledPalette.Primary)
                }
            },
        )
    }

    if (showVerifyPinDialog) {
        VaultPinDialog(
            title = "Unlock Hidden Albums",
            subtitle = "Enter your gallery vault PIN to view hidden folders.",
            confirmLabel = "Unlock",
            onDismiss = { showVerifyPinDialog = false },
            onSubmitPin = { entered ->
                if (vm.verifyPin(entered)) {
                    showVerifyPinDialog = false
                    vm.setHiddenUnlocked(true)
                    null
                } else {
                    "Incorrect PIN"
                }
            },
        )
    }

    if (showSetupPinDialog) {
        VaultPinDialog(
            title = if (state.settings.hasPinConfigured) "Change Vault PIN" else "Set Vault PIN",
            subtitle = "Used as a fallback or standalone lock for gallery-only hidden albums.",
            confirmLabel = "Save PIN",
            onDismiss = { showSetupPinDialog = false },
            onSubmitPin = { entered ->
                showSetupPinDialog = false
                vm.saveNewPin(entered)
                null
            },
        )
    }

    cameraDocScanResult?.let { scanned ->
        DocumentScanDialog(
            result = scanned,
            onDismiss = { cameraDocScanResult = null },
            onSaveCropped = { bitmap ->
                cameraDocScanResult = null
                uiScope.launch {
                    val saved = DocScanHelper.saveBitmapToGallery(context, bitmap)
                    if (saved != null) {
                        vm.refreshMediaDelta()
                        vm.emitMessage("Saved scanned document to Gallary/Scans")
                    } else {
                        vm.emitMessage("Failed to save scanned document")
                    }
                }
            },
            onCopied = vm::emitMessage,
        )
    }
}

package com.amoled.gallery

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.ui.GalleryDestination
import com.amoled.gallery.ui.GalleryViewModel
import com.amoled.gallery.ui.components.FloatingBottomNav
import com.amoled.gallery.ui.components.GalleryShellHeader
import com.amoled.gallery.ui.components.MultiSelectActionBar
import com.amoled.gallery.ui.components.VaultPinDialog
import com.amoled.gallery.ui.editor.EditorScreen
import com.amoled.gallery.ui.screens.AlbumsScreen
import com.amoled.gallery.ui.screens.CollectionDetailScreen
import com.amoled.gallery.ui.screens.MemoriesScreen
import com.amoled.gallery.ui.screens.PhotosScreen
import com.amoled.gallery.ui.screens.SettingsScreen
import com.amoled.gallery.ui.theme.AmoledGalleryTheme
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.util.VaultSecurityHelper

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AmoledGalleryTheme {
                GalleryRoot(activity = this)
            }
        }
    }
}

@Composable
private fun GalleryRoot(
    activity: FragmentActivity,
    vm: GalleryViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showVerifyPinDialog by remember { mutableStateOf(false) }
    var showSetupPinDialog by remember { mutableStateOf(false) }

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

    Scaffold(
        containerColor = AmoledPalette.Surface,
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
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledPalette.Surface)
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            when (val dest = state.destination) {
                is GalleryDestination.Editor -> {
                    EditorScreen(
                        item = dest.item,
                        convertHeifToJpeg = state.settings.convertHeifToJpeg,
                        onBack = vm::navigateBack,
                        onSaved = { uri ->
                            vm.onMediaExported(uri)
                            vm.navigateBack()
                        },
                        onShare = { vm.shareItems(listOf(it)) },
                        onNotify = vm::emitMessage,
                    )
                }

                is GalleryDestination.Settings -> {
                    SettingsScreen(
                        settings = state.settings,
                        cacheSizeLabel = state.cacheSizeLabel,
                        onBack = vm::navigateBack,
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
                        onGridColumnsChange = vm::setGridColumns,
                        onDefaultStartupTabChange = vm::setDefaultStartupTab,
                        onCacheLimitChange = vm::setCacheLimitGb,
                        onClearCache = vm::clearCache,
                    )
                }

                is GalleryDestination.CollectionDetail -> {
                    val detailItems = remember(dest, state.allMedia, state.settings) {
                        vm.itemsForDetail(dest)
                    }
                    CollectionDetailScreen(
                        detail = dest,
                        items = detailItems,
                        gridColumns = state.settings.gridColumns,
                        selectedUris = state.selectedUris,
                        selectMode = state.selectMode,
                        onBack = vm::navigateBack,
                        onTapItem = vm::onTileTapped,
                        onLongPressItem = vm::onTileLongPressed,
                        onRestoreAll = { vm.restoreFromTrash(detailItems.map { it.uri.toString() }) },
                        onEmptyTrash = vm::emptyTrash,
                    )
                }

                is GalleryDestination.Shell -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        GalleryShellHeader(
                            title = when (state.activeTab) {
                                StartupTab.PHOTOS -> "Gallery"
                                StartupTab.ALBUMS -> "Albums"
                                StartupTab.MEMORIES -> "Memories"
                            },
                            searchOpen = state.searchOpen,
                            searchQuery = state.searchQuery,
                            selectMode = state.selectMode,
                            onToggleSearch = vm::toggleSearch,
                            onSearchQueryChange = vm::updateSearchQuery,
                            onToggleSelectMode = vm::toggleSelectMode,
                            onOpenSettings = vm::openSettings,
                        )

                        when (state.activeTab) {
                            StartupTab.PHOTOS -> PhotosScreen(
                                state = state,
                                onSelectFilter = vm::setFilter,
                                onRequestPermission = { permissionLauncher.launch(requiredPermissions) },
                                onTapItem = vm::onTileTapped,
                                onLongPressItem = vm::onTileLongPressed,
                                modifier = Modifier.weight(1f),
                            )

                            StartupTab.ALBUMS -> AlbumsScreen(
                                state = state,
                                onOpenAlbum = vm::openAlbumDetail,
                                onTogglePinned = vm::toggleAlbumPinned,
                                onSetInOthers = vm::setAlbumInOthers,
                                onSetHidden = vm::setAlbumHidden,
                                onToggleOthersDrawer = vm::toggleOthersDrawer,
                                onRequestUnlockHidden = ::requestUnlockHidden,
                                onLockHidden = { vm.setHiddenUnlocked(false) },
                                modifier = Modifier.weight(1f),
                            )

                            StartupTab.MEMORIES -> MemoriesScreen(
                                state = state,
                                onOpenSmartCollection = vm::openSmartCollection,
                                onOpenCustomCollection = vm::openCustomCollection,
                                onAddCustomCollection = vm::addCustomCollection,
                                onRemoveCustomCollection = vm::removeCustomCollection,
                                onNotify = vm::emitMessage,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // Bottom floating nav or contextual multi-select bar
                    if (state.selectMode) {
                        val singleSelected = state.selectedUris.singleOrNull()?.let { uriStr ->
                            state.allMedia.firstOrNull { it.uri.toString() == uriStr }
                        }
                        MultiSelectActionBar(
                            selectedCount = state.selectedUris.size,
                            canEditSingle = singleSelected != null,
                            onSelectAll = { vm.selectAll(state.filteredPhotos) },
                            onShare = vm::shareSelected,
                            onEdit = { singleSelected?.let(vm::openEditor) },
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
}

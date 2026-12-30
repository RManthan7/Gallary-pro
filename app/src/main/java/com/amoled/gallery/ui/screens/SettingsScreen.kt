package com.amoled.gallery.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.phase2.ByokCloudClient
import com.amoled.gallery.phase2.CloudTextResult
import com.amoled.gallery.phase2.FaceScanProgress
import com.amoled.gallery.phase2.OcrScanProgress
import com.amoled.gallery.ui.theme.AccentPresets
import com.amoled.gallery.ui.theme.AmoledPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.video.AudioBalanceMath
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: GallerySettings,
    cacheSizeLabel: String,
    faceClusterCount: Int,
    faceScanProgress: FaceScanProgress,
    ocrIndexedCount: Int,
    ocrProgress: OcrScanProgress,
    cleanerFlaggedCount: Int,
    onBack: () -> Unit,
    onAccentHexChange: (String) -> Unit,
    onAudioBalanceChange: (Float) -> Unit = {},
    onMonoAudioChange: (Boolean) -> Unit = {},
    onGooglePhotosBackupChange: (Boolean) -> Unit,
    onOnThisDayChange: (Boolean) -> Unit,
    onToggleViewHiddenAlbums: (Boolean) -> Unit,
    onConfigureVaultPin: () -> Unit,
    onSecureSharingChange: (Boolean) -> Unit,
    onConvertHeifChange: (Boolean) -> Unit,
    onAutoGroupFacesP2Change: (Boolean) -> Unit,
    onScanFacesNow: () -> Unit,
    onReIndexFacesNow: () -> Unit,
    onClearFaceIndex: () -> Unit,
    onScanOcrNow: () -> Unit,
    onCancelOcrScan: () -> Unit = {},
    onClearOcrIndex: () -> Unit,
    onOpenCleaner: () -> Unit,
    onSaveSketchCloudConfig: (endpoint: String, apiKey: String) -> Unit,
    onGridColumnsChange: (Int) -> Unit,
    onDefaultStartupTabChange: (StartupTab) -> Unit,
    onCacheLimitChange: (Float) -> Unit,
    onTrashRetentionDaysChange: (Int) -> Unit = {},
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showByokDialog by remember { mutableStateOf(false) }
    var showCustomHexDialog by remember { mutableStateOf(false) }
    var aiExpanded by remember { mutableStateOf(true) }

    val activeHex = AccentPresets.normalizeHex(settings.accentHex)
    val activePreset = AccentPresets.All.firstOrNull { it.hex.equals(activeHex, ignoreCase = true) }
    val aiBusy = faceScanProgress.isRunning || ocrProgress.isRunning

    val versionLabel = remember(context) {
        runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            "v${pi.versionName ?: "1.0"}"
        }.getOrDefault("v1.0")
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Surface),
        contentPadding = PaddingValues(
            start = AmoledSpacing.PageMargin,
            end = AmoledSpacing.PageMargin,
            top = 12.dp,
            bottom = 40.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Minimal top header
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainer)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = AmoledPalette.OnSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmoledPalette.OnSurface,
                    )
                }
                Text(
                    text = "Gallary",
                    style = MonoSmTextStyle,
                    color = AmoledPalette.Primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.PrimaryContainer.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // 1. Appearance & Accent Color
        item {
            SettingsGroup(title = "Appearance & Accent Color") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        RowIcon(Icons.Outlined.Palette, tint = AmoledPalette.Primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Accent Color",
                                style = MaterialTheme.typography.bodyLarge,
                                color = AmoledPalette.OnSurface,
                            )
                            Text(
                                text = "${activePreset?.name ?: "Custom"} · $activeHex",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(AmoledPalette.Primary),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 36.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AccentPresets.All.forEach { preset ->
                            AccentSwatch(
                                color = preset.color,
                                selected = preset.hex.equals(activeHex, ignoreCase = true),
                                contentDescription = preset.name,
                                onClick = { onAccentHexChange(preset.hex) },
                            )
                        }
                        val isCustom = activePreset == null
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCustom) AccentPresets.colorForHex(activeHex)
                                    else AmoledPalette.SurfaceContainerHigh
                                )
                                .border(
                                    width = if (isCustom) 2.dp else 1.dp,
                                    color = if (isCustom) AmoledPalette.OnSurface else AmoledPalette.OutlineVariant,
                                    shape = CircleShape,
                                )
                                .clickable { showCustomHexDialog = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Custom hex",
                                tint = if (isCustom && AccentPresets.colorForHex(activeHex).luminance() > 0.36f) {
                                    Color.Black
                                } else {
                                    AmoledPalette.OnSurface
                                },
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                GroupDivider()

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RowIcon(Icons.Outlined.GridView)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Grid columns", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                        Text(
                            "Photos per row",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 4, 5).forEach { cols ->
                            MiniChoiceChip(
                                label = cols.toString(),
                                selected = settings.gridColumns == cols,
                                onClick = { onGridColumnsChange(cols) },
                            )
                        }
                    }
                }

                GroupDivider()

                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        RowIcon(Icons.Outlined.Tab)
                        Column {
                            Text("Startup tab", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                            Text(
                                "Default screen on launch",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StartupTab.entries.forEach { tab ->
                            MiniChoiceChip(
                                label = tab.label,
                                selected = settings.defaultStartupTab == tab,
                                onClick = { onDefaultStartupTabChange(tab) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // 2. Playback & Audio
        item {
            SettingsGroup(title = "Playback & Audio") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        RowIcon(Icons.Outlined.Headphones, tint = AmoledPalette.Primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Earbud L / R Balance", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                            Text(
                                "Live ExoPlayer stereo pan",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = AudioBalanceMath.formatBalanceLabel(settings.audioBalance),
                            style = MonoSmTextStyle,
                            color = AmoledPalette.Primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onAudioBalanceChange(0f) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("L", style = MonoSmTextStyle, color = AmoledPalette.OnSurfaceVariant)
                        Slider(
                            value = settings.audioBalance,
                            onValueChange = onAudioBalanceChange,
                            valueRange = -1f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = AmoledPalette.Primary,
                                activeTrackColor = AmoledPalette.Primary,
                                inactiveTrackColor = AmoledPalette.SurfaceContainerHighest,
                            ),
                            modifier = Modifier.weight(1f).height(32.dp),
                        )
                        Text("R", style = MonoSmTextStyle, color = AmoledPalette.OnSurfaceVariant)
                    }
                }

                GroupDivider()

                SwitchRow(
                    icon = Icons.Outlined.GraphicEq,
                    title = "Mono Audio",
                    subtitle = "Combine L+R channels for one earbud",
                    checked = settings.monoAudioEnabled,
                    onCheckedChange = onMonoAudioChange,
                )

                GroupDivider()

                NavRow(
                    icon = Icons.Outlined.Headphones,
                    title = "System Audio Balance",
                    subtitle = "Global Bluetooth earbud settings",
                    trailing = "Open",
                    onClick = { AudioBalanceMath.openSystemAudioBalanceSettings(context) },
                )
            }
        }

        // 3. Storage & Privacy
        item {
            val cacheUsageFraction = remember(cacheSizeLabel, settings.cacheLimitGb) {
                computeCacheFraction(cacheSizeLabel, settings.cacheLimitGb)
            }
            SettingsGroup(title = "Storage & Privacy") {
                SwitchRow(
                    icon = Icons.Outlined.Lock,
                    title = "View hidden albums",
                    subtitle = "Protected by biometric or Vault PIN",
                    checked = settings.showHiddenAlbums,
                    onCheckedChange = onToggleViewHiddenAlbums,
                )
                GroupDivider()

                NavRow(
                    icon = Icons.Outlined.Key,
                    title = if (settings.hasPinConfigured) "Change Vault PIN" else "Set Vault PIN",
                    subtitle = "Fallback lock for hidden albums",
                    trailing = if (settings.hasPinConfigured) "Set" else "Off",
                    onClick = onConfigureVaultPin,
                )
                GroupDivider()

                SwitchRow(
                    icon = Icons.Outlined.Security,
                    title = "Secure sharing",
                    subtitle = "Strip GPS & EXIF metadata on share",
                    checked = settings.secureSharingEnabled,
                    onCheckedChange = onSecureSharingChange,
                )
                GroupDivider()

                SwitchRow(
                    icon = Icons.Outlined.Image,
                    title = "Convert HEIF to JPEG",
                    subtitle = "Auto-convert before sharing",
                    checked = settings.convertHeifToJpeg,
                    onCheckedChange = onConvertHeifChange,
                )
                GroupDivider()

                SwitchRow(
                    icon = Icons.Outlined.CloudUpload,
                    title = "Google Photos backup",
                    subtitle = "Cloud sync preference hook",
                    checked = settings.googlePhotosBackupEnabled,
                    onCheckedChange = onGooglePhotosBackupChange,
                )
                GroupDivider()

                SwitchRow(
                    icon = Icons.Outlined.History,
                    title = "On this day",
                    subtitle = "Show flashback memories card",
                    checked = settings.onThisDayEnabled,
                    onCheckedChange = onOnThisDayChange,
                )
                GroupDivider()

                // Trash retention
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        RowIcon(Icons.Outlined.DeleteOutline)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Trash retention", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                            Text("Auto-expire Recycle Bin items", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant, maxLines = 1)
                        }
                        Text("${settings.trashRetentionDays}d", style = MonoSmTextStyle, color = AmoledPalette.Primary)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(7, 15, 30).forEach { days ->
                            MiniChoiceChip(
                                label = "$days days",
                                selected = settings.trashRetentionDays == days,
                                onClick = { onTrashRetentionDaysChange(days) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                GroupDivider()

                // Cache limit + sleek bar + clear action
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        RowIcon(Icons.Outlined.Storage)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Thumbnail cache", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                            Text(
                                "$cacheSizeLabel of ${String.format(Locale.US, "%.1f GB", settings.cacheLimitGb)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmoledPalette.Primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AmoledPalette.PrimaryContainer.copy(alpha = 0.7f))
                                .clickable(onClick = onClearCache)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }

                    LinearProgressIndicator(
                        progress = { cacheUsageFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 36.dp)
                            .height(5.dp)
                            .clip(CircleShape),
                        color = if (cacheUsageFraction > 0.85f) AmoledPalette.Error else AmoledPalette.Primary,
                        trackColor = AmoledPalette.SurfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(0.5f, 1.0f, 2.0f, 4.0f).forEach { limit ->
                            MiniChoiceChip(
                                label = String.format(Locale.US, "%.1fG", limit),
                                selected = settings.cacheLimitGb == limit,
                                onClick = { onCacheLimitChange(limit) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // 4. On-Device AI (Collapsible sleek group)
        item {
            val chevronRot by animateFloatAsState(if (aiExpanded) 180f else 0f, label = "ai_chevron")
            SettingsGroup(
                title = "On-Device AI",
                trailingLabel = if (aiBusy) "ACTIVE" else "LOCAL",
                accentTrailing = aiBusy,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { aiExpanded = !aiExpanded }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RowIcon(Icons.Outlined.AutoAwesome, tint = AmoledPalette.Primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI Engines", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                        Text(
                            if (aiBusy) "Indexing in background..." else "$faceClusterCount people · $ocrIndexedCount OCR",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = AmoledPalette.OnSurfaceVariant,
                        modifier = Modifier.size(20.dp).rotate(chevronRot),
                    )
                }

                AnimatedVisibility(
                    visible = aiExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column {
                        GroupDivider()

                        // People & Faces
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                RowIcon(Icons.Outlined.Face)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-group Faces", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                                    Text(
                                        if (faceScanProgress.isRunning) faceScanProgress.engineLabel else "$faceClusterCount clusters on device",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledPalette.OnSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                CompactSwitch(
                                    checked = settings.autoGroupFacesAndHdP2,
                                    onCheckedChange = onAutoGroupFacesP2Change,
                                )
                            }
                            if (faceScanProgress.isRunning) {
                                CompactProgressRow(
                                    processed = faceScanProgress.processedCount,
                                    total = faceScanProgress.totalCount,
                                    modifier = Modifier.padding(start = 36.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PrimaryMiniButton(
                                    label = if (faceScanProgress.isRunning) "Scanning..." else "Scan",
                                    enabled = !faceScanProgress.isRunning,
                                    onClick = onScanFacesNow,
                                    modifier = Modifier.weight(1f),
                                )
                                SubtleMiniButton("Re-index", enabled = !faceScanProgress.isRunning, onClick = onReIndexFacesNow)
                                SubtleMiniButton("Reset", enabled = !faceScanProgress.isRunning, onClick = onClearFaceIndex)
                            }
                        }

                        GroupDivider()

                        // Smart Search / OCR
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                RowIcon(Icons.Outlined.DocumentScanner)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Smart Search / OCR", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                                    Text(
                                        if (ocrProgress.isRunning) "Reading text from photos..." else "$ocrIndexedCount photos indexed",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledPalette.OnSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (ocrProgress.isRunning) {
                                CompactProgressRow(
                                    processed = ocrProgress.processedCount,
                                    total = ocrProgress.totalCount,
                                    modifier = Modifier.padding(start = 36.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PrimaryMiniButton(
                                    label = if (ocrProgress.isRunning) "Indexing..." else "Index OCR",
                                    enabled = !ocrProgress.isRunning,
                                    onClick = onScanOcrNow,
                                    modifier = Modifier.weight(1f),
                                )
                                if (ocrProgress.isRunning) {
                                    SubtleMiniButton("Cancel", enabled = true, onClick = onCancelOcrScan)
                                } else {
                                    SubtleMiniButton("Clear", enabled = true, onClick = onClearOcrIndex)
                                }
                            }
                        }

                        GroupDivider()

                        NavRow(
                            icon = Icons.Outlined.CleaningServices,
                            title = "Duplicate & Blurry Cleaner",
                            subtitle = "Review flagged shots before Trash",
                            trailing = if (cleanerFlaggedCount > 0) "$cleanerFlaggedCount" else "Open",
                            onClick = onOpenCleaner,
                        )

                        GroupDivider()

                        NavRow(
                            icon = Icons.Outlined.Cloud,
                            title = "Sketch-to-Image Cloud",
                            subtitle = "Optional BYOK API · local by default",
                            trailing = if (settings.hasSketchCloudConfigured) "BYOK" else "Local",
                            onClick = { showByokDialog = true },
                        )
                    }
                }
            }
        }

        // 5. About
        item {
            SettingsGroup(title = "About") {
                NavRow(
                    icon = Icons.Outlined.Info,
                    title = "Gallary",
                    subtitle = "com.amoled.gallery · AMOLED Studio",
                    trailing = versionLabel,
                    showChevron = false,
                    onClick = {},
                )
                GroupDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RowIcon(Icons.Outlined.PrivacyTip, tint = AmoledPalette.Primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local-first privacy", style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                        Text(
                            "Photos, faces, and OCR stay on your device",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (showCustomHexDialog) {
        var hexInput by remember(activeHex) { mutableStateOf(activeHex) }
        val parsedColor = AccentPresets.parseHexOrNull(hexInput)
        AlertDialog(
            onDismissRequest = { showCustomHexDialog = false },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Custom Accent Hex", color = AmoledPalette.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(parsedColor ?: AmoledPalette.SurfaceContainerHighest)
                                .border(1.5.dp, AmoledPalette.Outline, CircleShape),
                        )
                        Column {
                            Text(
                                text = if (parsedColor != null) "Preview" else "Enter valid #RRGGBB",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (parsedColor != null) AmoledPalette.OnSurface else AmoledPalette.Error,
                            )
                            Text(
                                text = "Applies immediately across Gallary",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { hexInput = it.take(7).uppercase() },
                        label = { Text("Hex Color") },
                        placeholder = { Text("#00F0FF") },
                        singleLine = true,
                        isError = parsedColor == null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmoledPalette.Primary,
                            focusedLabelColor = AmoledPalette.Primary,
                            cursorColor = AmoledPalette.Primary,
                        ),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedColor != null,
                    onClick = {
                        onAccentHexChange(AccentPresets.normalizeHex(hexInput))
                        showCustomHexDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmoledPalette.Primary,
                        contentColor = AmoledPalette.OnPrimary,
                    ),
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomHexDialog = false }) {
                    Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
                }
            },
        )
    }

    if (showByokDialog) {
        val scope = rememberCoroutineScope()
        var endpoint by remember(settings.sketchCloudEndpoint) { mutableStateOf(settings.sketchCloudEndpoint) }
        var apiKey by remember(settings.sketchCloudApiKey) { mutableStateOf(settings.sketchCloudApiKey) }
        var isTesting by remember { mutableStateOf(false) }
        var testStatusOk by remember { mutableStateOf<Boolean?>(null) }
        var testStatusMessage by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showByokDialog = false },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Cloud AI (BYOK)", color = AmoledPalette.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Optional HTTPS endpoint (supports Google AI Studio Gemini generateContent & OpenAI-compatible Vision/image endpoints). Leave empty to stay 100% on-device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = {
                            endpoint = it
                            testStatusOk = null
                            testStatusMessage = null
                        },
                        label = { Text("HTTPS Endpoint URL") },
                        placeholder = { Text("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            testStatusOk = null
                            testStatusMessage = null
                        },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (isTesting) return@OutlinedButton
                                val cleanEp = ByokCloudClient.sanitizeEndpoint(endpoint)
                                val cleanKey = ByokCloudClient.sanitizeApiKey(apiKey)
                                endpoint = cleanEp
                                apiKey = cleanKey
                                isTesting = true
                                testStatusOk = null
                                testStatusMessage = null
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        ByokCloudClient.testConnection(cleanEp, cleanKey)
                                    }
                                    isTesting = false
                                    when (result) {
                                        is CloudTextResult.Success -> {
                                            testStatusOk = true
                                            testStatusMessage = "Connected"
                                        }
                                        is CloudTextResult.Failure -> {
                                            testStatusOk = false
                                            testStatusMessage = result.reason
                                        }
                                    }
                                }
                            },
                            enabled = !isTesting,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(
                                    color = AmoledPalette.Primary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Testing...", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.OnSurface)
                            } else {
                                Text("Test", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.Primary)
                            }
                        }
                        if (testStatusOk == true && !testStatusMessage.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = Color(0xFF22C55E),
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = testStatusMessage.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF22C55E),
                                )
                            }
                        }
                    }
                    if (testStatusOk == false && !testStatusMessage.isNullOrBlank()) {
                        Text(
                            text = testStatusMessage.orEmpty(),
                            style = MonoSmTextStyle.copy(fontSize = 11.sp),
                            color = AmoledPalette.Error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AmoledPalette.ErrorContainer.copy(alpha = 0.35f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanEp = ByokCloudClient.sanitizeEndpoint(endpoint)
                        val cleanKey = ByokCloudClient.sanitizeApiKey(apiKey)
                        showByokDialog = false
                        onSaveSketchCloudConfig(cleanEp, cleanKey)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmoledPalette.Primary,
                        contentColor = AmoledPalette.OnPrimary,
                    ),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showByokDialog = false
                        onSaveSketchCloudConfig("", "")
                    },
                ) { Text("Local Only", color = AmoledPalette.OnSurfaceVariant) }
            },
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    trailingLabel: String? = null,
    accentTrailing: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = AmoledPalette.OnSurfaceVariant,
            )
            if (trailingLabel != null) {
                Text(
                    text = trailingLabel,
                    style = MonoSmTextStyle,
                    color = if (accentTrailing) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(AmoledPalette.SurfaceContainerLow)
                .border(0.5.dp, AmoledPalette.OutlineVariant.copy(alpha = 0.55f), RoundedCornerShape(20.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 52.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = AmoledPalette.OutlineVariant.copy(alpha = 0.45f),
    )
}

@Composable
private fun RowIcon(
    icon: ImageVector,
    tint: Color = AmoledPalette.OnSurfaceVariant,
) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(22.dp),
    )
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RowIcon(icon)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CompactSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CompactSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = AmoledPalette.OnPrimary,
            checkedTrackColor = AmoledPalette.Primary,
            uncheckedThumbColor = AmoledPalette.Outline,
            uncheckedTrackColor = AmoledPalette.SurfaceContainerHigh,
            uncheckedBorderColor = AmoledPalette.OutlineVariant,
        ),
    )
}

@Composable
private fun NavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: String,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = showChevron, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RowIcon(icon)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(text = trailing, style = MonoSmTextStyle, color = AmoledPalette.Primary)
        if (showChevron) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = AmoledPalette.OnSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AccentSwatch(
    color: Color,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) AmoledPalette.OnSurface else Color.White.copy(alpha = 0.14f),
                shape = CircleShape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = contentDescription,
                tint = if (color.luminance() > 0.36f) Color(0xFF0A0D0E) else Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun MiniChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompactProgressRow(
    processed: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    val safeTotal = total.coerceAtLeast(1)
    val fraction = (processed.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LinearProgressIndicator(
            progress = { if (total <= 0) 0f else fraction },
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape),
            color = AmoledPalette.Primary,
            trackColor = AmoledPalette.SurfaceContainerHighest,
            strokeCap = StrokeCap.Round,
        )
        Text(
            text = "$processed/$total",
            style = MonoSmTextStyle,
            color = AmoledPalette.Primary,
        )
    }
}

@Composable
private fun PrimaryMiniButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (enabled) AmoledPalette.PrimaryContainer else AmoledPalette.SurfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) AmoledPalette.OnPrimaryContainer else AmoledPalette.OnSurfaceVariant,
        )
    }
}

@Composable
private fun SubtleMiniButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = if (enabled) 1f else 0.5f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) AmoledPalette.OnSurfaceVariant else AmoledPalette.Outline,
        )
    }
}

internal fun computeCacheFraction(cacheSizeLabel: String, limitGb: Float): Float {
    val limitMb = (limitGb * 1024f).coerceAtLeast(1f)
    val parts = cacheSizeLabel.trim().split(Regex("\\s+"))
    val value = parts.firstOrNull()?.toFloatOrNull() ?: return 0f
    val unit = parts.getOrNull(1)?.uppercase(Locale.US) ?: "MB"
    val usedMb = when (unit) {
        "GB" -> value * 1024f
        "KB" -> value / 1024f
        "B" -> value / (1024f * 1024f)
        else -> value
    }
    return (usedMb / limitMb).coerceIn(0f, 1f)
}

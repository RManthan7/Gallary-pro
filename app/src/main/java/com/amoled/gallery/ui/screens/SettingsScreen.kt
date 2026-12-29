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
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.phase2.FaceScanProgress
import com.amoled.gallery.phase2.OcrScanProgress
import com.amoled.gallery.ui.theme.AccentPresets
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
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
    var showByokDialog by remember { mutableStateOf(false) }
    var showCustomHexDialog by remember { mutableStateOf(false) }
    var aiSectionExpanded by remember { mutableStateOf(true) }

    val activeHex = AccentPresets.normalizeHex(settings.accentHex)
    val activePreset = AccentPresets.All.firstOrNull { it.hex.equals(activeHex, ignoreCase = true) }
    val aiBusy = faceScanProgress.isRunning || ocrProgress.isRunning

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Surface),
        contentPadding = PaddingValues(
            start = AmoledSpacing.PageMargin,
            end = AmoledSpacing.PageMargin,
            top = 12.dp,
            bottom = 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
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
                    Text(
                        text = "Gallary · AMOLED Studio Preferences",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                }
            }
        }

        // 1. Appearance & Startup (with Accent Theme Picker)
        item {
            SettingsSectionCard(
                icon = Icons.Outlined.Palette,
                title = "Appearance & Startup",
                subtitle = "Pure AMOLED black with custom accent",
            ) {
                // Accent Color Picker
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Accent Color",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = AmoledPalette.OnSurface,
                            )
                            Text(
                                text = activePreset?.name ?: "Custom Hex",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AmoledPalette.PrimaryContainer)
                                .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.55f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = activeHex,
                                style = MonoSmTextStyle,
                                color = AmoledPalette.OnPrimaryContainer,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AccentPresets.All.forEach { preset ->
                            val selected = preset.hex.equals(activeHex, ignoreCase = true)
                            AccentSwatchButton(
                                color = preset.color,
                                selected = selected,
                                contentDescription = preset.name,
                                onClick = { onAccentHexChange(preset.hex) },
                            )
                        }
                        // Custom Hex Button
                        val isCustomSelected = activePreset == null
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCustomSelected) AccentPresets.colorForHex(activeHex)
                                    else AmoledPalette.SurfaceContainerHigh
                                )
                                .border(
                                    width = if (isCustomSelected) 2.5.dp else 1.dp,
                                    color = if (isCustomSelected) AmoledPalette.OnSurface else AmoledPalette.Outline,
                                    shape = CircleShape,
                                )
                                .clickable { showCustomHexDialog = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Custom hex color",
                                tint = if (isCustomSelected) {
                                    if (AccentPresets.colorForHex(activeHex).luminance() > 0.36f) Color.Black else Color.White
                                } else {
                                    AmoledPalette.OnSurface
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    // Live Mini Accent Preview Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Sm))
                            .background(AmoledPalette.SurfaceContainerLow)
                            .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Sm))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AmoledPalette.Primary)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Active",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmoledPalette.OnPrimary,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(AmoledPalette.SurfaceContainerHighest),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.68f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(AmoledPalette.Primary),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .border(2.dp, AmoledPalette.Primary, CircleShape)
                                .padding(3.dp)
                                .background(AmoledPalette.Primary, CircleShape),
                        )
                    }
                }

                SettingsDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconBadge(Icons.Outlined.GridView)
                        Column {
                            Text("Grid columns", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                            Text("Items per row in photo grids", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 4, 5).forEach { cols ->
                            ChoicePill(
                                label = cols.toString(),
                                selected = settings.gridColumns == cols,
                                onClick = { onGridColumnsChange(cols) },
                            )
                        }
                    }
                }

                SettingsDivider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconBadge(Icons.Outlined.Tab)
                        Column {
                            Text("Default startup tab", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                            Text("Screen opened when Gallary launches", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StartupTab.entries.forEach { tab ->
                            ChoicePill(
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

        // Audio & Earbuds (Left/Right balance, Mono downmix, System Accessibility shortcut)
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            SettingsSectionCard(
                icon = Icons.Outlined.Headphones,
                title = "Audio & Earbuds",
                subtitle = "Per-video L/R balance & Bluetooth shortcut",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Left / Right Balance", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                            Text("Live ExoPlayer channel panning", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = AudioBalanceMath.formatBalanceLabel(settings.audioBalance),
                                style = MonoSmTextStyle,
                                color = AmoledPalette.Primary,
                            )
                            Text(
                                text = "Center",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmoledPalette.OnPrimaryContainer,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AmoledPalette.PrimaryContainer)
                                    .clickable { onAudioBalanceChange(0f) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                            modifier = Modifier.weight(1f),
                        )
                        Text("R", style = MonoSmTextStyle, color = AmoledPalette.OnSurfaceVariant)
                    }
                }

                SettingsDivider()

                ToggleSettingRow(
                    icon = Icons.Outlined.GraphicEq,
                    title = "Mono Audio (Downmix)",
                    subtitle = "Merge stereo L+R channels for single-earbud listening",
                    checked = settings.monoAudioEnabled,
                    onCheckedChange = onMonoAudioChange,
                )

                SettingsNavRow(
                    icon = Icons.Outlined.Headphones,
                    title = "System Audio Balance",
                    subtitle = "Open Android Accessibility for global Bluetooth earbuds",
                    badgeText = "Open",
                    onClick = { AudioBalanceMath.openSystemAudioBalanceSettings(ctx) },
                )
            }
        }

        // 2. Privacy & Backup
        item {
            SettingsSectionCard(
                icon = Icons.Outlined.Shield,
                title = "Privacy & Backup",
                subtitle = "Vault security, sharing hygiene & cloud",
            ) {
                ToggleSettingRow(
                    icon = Icons.Outlined.Lock,
                    title = "View hidden albums",
                    subtitle = "Gallery-only hiding protected by biometric or PIN",
                    checked = settings.showHiddenAlbums,
                    onCheckedChange = onToggleViewHiddenAlbums,
                )
                SettingsNavRow(
                    icon = Icons.Outlined.Key,
                    title = if (settings.hasPinConfigured) "Change Vault PIN" else "Set Vault PIN",
                    subtitle = "Fallback lock when biometrics unavailable",
                    badgeText = if (settings.hasPinConfigured) "Configured" else "Not set",
                    onClick = onConfigureVaultPin,
                )
                SettingsDivider()

                ToggleSettingRow(
                    icon = Icons.Outlined.Security,
                    title = "Secure sharing",
                    subtitle = "Strip GPS location & camera EXIF on share",
                    checked = settings.secureSharingEnabled,
                    onCheckedChange = onSecureSharingChange,
                )
                SettingsDivider()

                ToggleSettingRow(
                    icon = Icons.Outlined.Image,
                    title = "Convert HEIF before sending",
                    subtitle = "Auto-convert .heic/.heif images to JPEG",
                    checked = settings.convertHeifToJpeg,
                    onCheckedChange = onConvertHeifChange,
                )
                SettingsDivider()

                ToggleSettingRow(
                    icon = Icons.Outlined.CloudUpload,
                    title = "Google Photos backup",
                    subtitle = "Cloud backup preference hook",
                    checked = settings.googlePhotosBackupEnabled,
                    onCheckedChange = onGooglePhotosBackupChange,
                )
                SettingsDivider()

                ToggleSettingRow(
                    icon = Icons.Outlined.History,
                    title = "On this day",
                    subtitle = "Show flashback memories card",
                    checked = settings.onThisDayEnabled,
                    onCheckedChange = onOnThisDayChange,
                )
            }
        }

        // 3. On-Device AI (Collapsible card with real progress bars)
        item {
            val chevronRotation by animateFloatAsState(
                targetValue = if (aiSectionExpanded) 180f else 0f,
                label = "ai_expand_chevron",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainer)
                    .border(
                        width = 1.dp,
                        color = if (aiBusy) AmoledPalette.Primary.copy(alpha = 0.55f) else AmoledPalette.OutlineVariant,
                        shape = RoundedCornerShape(AmoledRadius.Md),
                    )
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { aiSectionExpanded = !aiSectionExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconBadge(Icons.Outlined.AutoAwesome, accent = true)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "On-Device AI",
                            style = MaterialTheme.typography.titleMedium,
                            color = AmoledPalette.OnSurface,
                        )
                        Text(
                            text = if (aiBusy) "Background indexing in progress..." else "$faceClusterCount people · $ocrIndexedCount OCR indexed",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (aiBusy) AmoledPalette.PrimaryContainer else AmoledPalette.SurfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = if (aiBusy) "ACTIVE" else "LOCAL",
                            style = MonoSmTextStyle,
                            color = if (aiBusy) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = if (aiSectionExpanded) "Collapse" else "Expand",
                        tint = AmoledPalette.OnSurfaceVariant,
                        modifier = Modifier.rotate(chevronRotation),
                    )
                }

                AnimatedVisibility(
                    visible = aiSectionExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier.padding(top = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsDivider()

                        // People & Faces
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToggleSettingRow(
                                icon = Icons.Outlined.Face,
                                title = "Auto-group Faces & HD",
                                subtitle = if (faceScanProgress.isRunning) {
                                    "Engine: ${faceScanProgress.engineLabel}"
                                } else {
                                    "$faceClusterCount people grouped locally"
                                },
                                checked = settings.autoGroupFacesAndHdP2,
                                onCheckedChange = onAutoGroupFacesP2Change,
                            )
                            if (faceScanProgress.isRunning) {
                                ScanProgressBar(
                                    label = "Face Clustering",
                                    processed = faceScanProgress.processedCount,
                                    total = faceScanProgress.totalCount,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ActionPill(
                                    label = if (faceScanProgress.isRunning) "Scanning..." else "Scan Faces",
                                    enabled = !faceScanProgress.isRunning,
                                    onClick = onScanFacesNow,
                                    modifier = Modifier.weight(1f),
                                )
                                SecondaryPill("Re-index", enabled = !faceScanProgress.isRunning, onClick = onReIndexFacesNow)
                                SecondaryPill("Reset", enabled = !faceScanProgress.isRunning, onClick = onClearFaceIndex)
                            }
                        }

                        SettingsDivider()

                        // Smart Search / OCR
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                IconBadge(Icons.Outlined.DocumentScanner)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Smart Search / OCR", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                                    Text(
                                        text = if (ocrProgress.isRunning) {
                                            "Extracting on-device text from photos..."
                                        } else {
                                            "$ocrIndexedCount photos indexed for text search & Smart Tags"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledPalette.OnSurfaceVariant,
                                    )
                                }
                            }
                            if (ocrProgress.isRunning) {
                                ScanProgressBar(
                                    label = "OCR Indexing",
                                    processed = ocrProgress.processedCount,
                                    total = ocrProgress.totalCount,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ActionPill(
                                    label = if (ocrProgress.isRunning) "Indexing..." else "Index OCR Text",
                                    enabled = !ocrProgress.isRunning,
                                    onClick = onScanOcrNow,
                                    modifier = Modifier.weight(1f),
                                )
                                if (ocrProgress.isRunning) {
                                    SecondaryPill("Cancel", enabled = true, onClick = onCancelOcrScan)
                                } else {
                                    SecondaryPill("Clear", enabled = true, onClick = onClearOcrIndex)
                                }
                            }
                        }

                        SettingsDivider()

                        SettingsNavRow(
                            icon = Icons.Outlined.CleaningServices,
                            title = "Duplicate & Blurry Cleaner",
                            subtitle = "Review flagged shots safely before Trash",
                            badgeText = if (cleanerFlaggedCount > 0) "$cleanerFlaggedCount flagged" else "Open",
                            onClick = onOpenCleaner,
                        )

                        SettingsNavRow(
                            icon = Icons.Outlined.Cloud,
                            title = "Sketch-to-Image Cloud (BYOK)",
                            subtitle = "Optional HTTPS API; works offline by default",
                            badgeText = if (settings.hasSketchCloudConfigured) "Active" else "Local only",
                            onClick = { showByokDialog = true },
                        )
                    }
                }
            }
        }

        // 4. Storage & Cache
        item {
            val cacheUsageFraction = remember(cacheSizeLabel, settings.cacheLimitGb) {
                computeCacheFraction(cacheSizeLabel, settings.cacheLimitGb)
            }
            SettingsSectionCard(
                icon = Icons.Outlined.Storage,
                title = "Storage & Cache",
                subtitle = "Keep scrolling fast and memory bounded",
            ) {
                // Trash retention selector (7 / 15 / 30 days)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Trash retention", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                            Text("Auto-clear Gallary Trash after expiry", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                        }
                        Text(
                            text = "${settings.trashRetentionDays} days",
                            style = MonoSmTextStyle,
                            color = AmoledPalette.Primary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(7, 15, 30).forEach { days ->
                            ChoicePill(
                                label = "$days days",
                                selected = settings.trashRetentionDays == days,
                                onClick = { onTrashRetentionDaysChange(days) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                SettingsDivider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Cache limit", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                            Text("Used: $cacheSizeLabel", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                        }
                        Text(
                            text = String.format(Locale.US, "%.1f GB max", settings.cacheLimitGb),
                            style = MonoSmTextStyle,
                            color = AmoledPalette.Primary,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { cacheUsageFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape),
                        color = if (cacheUsageFraction > 0.85f) AmoledPalette.Error else AmoledPalette.Primary,
                        trackColor = AmoledPalette.SurfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(0.5f, 1.0f, 2.0f, 4.0f).forEach { limit ->
                        ChoicePill(
                            label = String.format(Locale.US, "%.1f GB", limit),
                            selected = settings.cacheLimitGb == limit,
                            onClick = { onCacheLimitChange(limit) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                        .background(AmoledPalette.SurfaceContainerLow)
                        .clickable(onClick = onClearCache)
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = AmoledPalette.Primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Clear Thumbnail & Share Cache",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledPalette.Primary,
                    )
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
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(parsedColor ?: AmoledPalette.SurfaceContainerHighest)
                                .border(2.dp, AmoledPalette.Outline, CircleShape),
                        )
                        Column {
                            Text(
                                text = if (parsedColor != null) "Live preview" else "Enter valid #RRGGBB",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (parsedColor != null) AmoledPalette.OnSurface else AmoledPalette.Error,
                            )
                            Text(
                                text = "Applied immediately across Gallary",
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
        var endpoint by remember(settings.sketchCloudEndpoint) { mutableStateOf(settings.sketchCloudEndpoint) }
        var apiKey by remember(settings.sketchCloudApiKey) { mutableStateOf(settings.sketchCloudApiKey) }
        AlertDialog(
            onDismissRequest = { showByokDialog = false },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Sketch-to-Image Cloud (BYOK)", color = AmoledPalette.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Leave blank to stay 100% on-device. Keys are stored only locally on your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text("HTTPS Endpoint URL") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showByokDialog = false
                        onSaveSketchCloudConfig(endpoint, apiKey)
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
                ) { Text("Use Local Only", color = AmoledPalette.OnSurfaceVariant) }
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AmoledRadius.Md))
            .background(AmoledPalette.SurfaceContainer)
            .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconBadge(icon, accent = true)
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
            }
        }
        SettingsDivider()
        content()
    }
}

@Composable
private fun IconBadge(
    icon: ImageVector,
    accent: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (accent) AmoledPalette.PrimaryContainer else AmoledPalette.SurfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(color = AmoledPalette.OutlineVariant.copy(alpha = 0.7f), thickness = 1.dp)
}

@Composable
private fun AccentSwatchButton(
    color: Color,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) AmoledPalette.OnSurface else Color.White.copy(alpha = 0.16f),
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
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ScanProgressBar(
    label: String,
    processed: Int,
    total: Int,
) {
    val safeTotal = total.coerceAtLeast(1)
    val fraction = (processed.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    val percent = (fraction * 100f).toInt()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .background(AmoledPalette.SurfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$label · $processed / $total",
                style = MaterialTheme.typography.bodySmall,
                color = AmoledPalette.OnSurface,
            )
            Text(
                text = "$percent%",
                style = MonoSmTextStyle,
                color = AmoledPalette.Primary,
            )
        }
        LinearProgressIndicator(
            progress = { if (total <= 0) 0f else fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = AmoledPalette.Primary,
            trackColor = AmoledPalette.SurfaceContainerHighest,
            strokeCap = StrokeCap.Round,
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .background(AmoledPalette.SurfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AmoledPalette.Primary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
        }
        Text(
            text = badgeText,
            style = MonoSmTextStyle,
            color = AmoledPalette.Primary,
        )
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = AmoledPalette.OnSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ActionPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (enabled) AmoledPalette.PrimaryContainer else AmoledPalette.SurfaceContainerHigh)
            .border(
                width = 1.dp,
                color = if (enabled) AmoledPalette.Primary.copy(alpha = 0.4f) else AmoledPalette.OutlineVariant,
                shape = CircleShape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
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
private fun SecondaryPill(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) AmoledPalette.OnSurfaceVariant else AmoledPalette.Outline,
        )
    }
}

@Composable
private fun ToggleSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon)
        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledPalette.OnPrimary,
                checkedTrackColor = AmoledPalette.Primary,
                uncheckedThumbColor = AmoledPalette.Outline,
                uncheckedTrackColor = AmoledPalette.SurfaceContainerHigh,
            ),
        )
    }
}

@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
            .border(
                width = 1.dp,
                color = if (selected) AmoledPalette.Primary else AmoledPalette.OutlineVariant,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MonoSmTextStyle,
            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
            maxLines = 1,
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

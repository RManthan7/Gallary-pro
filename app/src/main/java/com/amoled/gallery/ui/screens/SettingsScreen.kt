package com.amoled.gallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.phase2.FaceScanProgress
import com.amoled.gallery.phase2.OcrScanProgress
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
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
    onClearOcrIndex: () -> Unit,
    onOpenCleaner: () -> Unit,
    onSaveSketchCloudConfig: (endpoint: String, apiKey: String) -> Unit,
    onGridColumnsChange: (Int) -> Unit,
    onDefaultStartupTabChange: (StartupTab) -> Unit,
    onCacheLimitChange: (Float) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showByokDialog by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Surface),
        contentPadding = PaddingValues(AmoledSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = AmoledPalette.OnSurface,
                    )
                }
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmoledPalette.OnSurface,
                )
            }
        }

        // Main Preferences
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainer)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ToggleSettingRow(
                    title = "Google Photos backup",
                    subtitle = "Cloud backup preference hook",
                    checked = settings.googlePhotosBackupEnabled,
                    onCheckedChange = onGooglePhotosBackupChange,
                )
                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                ToggleSettingRow(
                    title = "On this day",
                    subtitle = "Show flashback memories card",
                    checked = settings.onThisDayEnabled,
                    onCheckedChange = onOnThisDayChange,
                )
                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                ToggleSettingRow(
                    title = "View hidden albums (PIN/Bio)",
                    subtitle = "Gallery-only hiding protected by biometric or PIN",
                    checked = settings.showHiddenAlbums,
                    onCheckedChange = onToggleViewHiddenAlbums,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .clickable(onClick = onConfigureVaultPin)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (settings.hasPinConfigured) "Change Vault PIN" else "Set Vault PIN",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmoledPalette.OnSurface,
                    )
                    Text(
                        text = if (settings.hasPinConfigured) "Configured" else "Not set",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                    )
                }
                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                ToggleSettingRow(
                    title = "Secure sharing",
                    subtitle = "Strip GPS location & camera EXIF before sending",
                    checked = settings.secureSharingEnabled,
                    onCheckedChange = onSecureSharingChange,
                )
                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                ToggleSettingRow(
                    title = "Convert HEIF before sending",
                    subtitle = "Auto-convert .heic/.heif images to JPEG on share",
                    checked = settings.convertHeifToJpeg,
                    onCheckedChange = onConvertHeifChange,
                )
            }
        }

        // On-Device AI & Cleaner Controls
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainer)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("On-Device AI", style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)

                ToggleSettingRow(
                    title = "Auto-group Faces & HD",
                    subtitle = if (faceScanProgress.isRunning) {
                        "Indexing ${faceScanProgress.processedCount}/${faceScanProgress.totalCount} (${faceScanProgress.engineLabel})"
                    } else {
                        "$faceClusterCount people grouped locally"
                    },
                    checked = settings.autoGroupFacesAndHdP2,
                    onCheckedChange = onAutoGroupFacesP2Change,
                )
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
                    SecondaryPill("Re-index", onClick = onReIndexFacesNow)
                    SecondaryPill("Reset", onClick = onClearFaceIndex)
                }

                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Smart Search / OCR", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                    Text(
                        text = if (ocrProgress.isRunning) {
                            "Reading text ${ocrProgress.processedCount}/${ocrProgress.totalCount}..."
                        } else {
                            "$ocrIndexedCount photos indexed for text search & Smart Tags"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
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
                        SecondaryPill("Clear", onClick = onClearOcrIndex)
                    }
                }

                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .clickable(onClick = onOpenCleaner)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Duplicate & Blurry Cleaner", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                    Text(
                        text = if (cleanerFlaggedCount > 0) "$cleanerFlaggedCount flagged" else "Open",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .clickable { showByokDialog = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sketch-to-Image Cloud (BYOK)", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                        Text("Optional API fallback; works offline by default", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                    }
                    Text(
                        text = if (settings.hasSketchCloudConfigured) "Active" else "Local only",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                    )
                }
            }
        }

        // Display & Startup
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainer)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Display & Startup", style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Grid columns", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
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

                HorizontalDivider(color = AmoledPalette.OutlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Default startup tab", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StartupTab.entries.forEach { tab ->
                            ChoicePill(
                                label = tab.label,
                                selected = settings.defaultStartupTab == tab,
                                onClick = { onDefaultStartupTabChange(tab) },
                            )
                        }
                    }
                }
            }
        }

        // Storage & Cache Limit
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainer)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Cache limit", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                        Text("Current usage: $cacheSizeLabel", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f GB", settings.cacheLimitGb),
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.5f, 1.0f, 2.0f, 4.0f).forEach { limit ->
                        ChoicePill(
                            label = String.format(Locale.US, "%.1f GB", limit),
                            selected = settings.cacheLimitGb == limit,
                            onClick = { onCacheLimitChange(limit) },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                        .clickable(onClick = onClearCache)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Clear Thumbnail & Share Cache",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledPalette.Primary,
                    )
                }
            }
        }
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
private fun ActionPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(AmoledPalette.PrimaryContainer)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = AmoledPalette.OnPrimaryContainer,
        )
    }
}

@Composable
private fun SecondaryPill(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = AmoledPalette.OnSurfaceVariant,
        )
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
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
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MonoSmTextStyle,
            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
        )
    }
}

package com.amoled.gallery.data

import androidx.compose.runtime.Immutable

@Immutable
data class GallerySettings(
    val googlePhotosBackupEnabled: Boolean = false,
    val onThisDayEnabled: Boolean = true,
    val showHiddenAlbums: Boolean = false,
    val secureSharingEnabled: Boolean = true,
    val convertHeifToJpeg: Boolean = true,
    val autoGroupFacesAndHdP2: Boolean = false,
    val gridColumns: Int = 3,
    val defaultStartupTab: StartupTab = StartupTab.PHOTOS,
    val cacheLimitGb: Float = 2.0f,
    val accentHex: String = "#00F0FF",
    val trashRetentionDays: Int = 30,
    val audioBalance: Float = 0f,
    val monoAudioEnabled: Boolean = false,

    // Album customization (persisted strictly gallery-only; never renames device folders)
    val pinnedAlbumIds: Set<String> = emptySet(),
    val othersAlbumIds: Set<String> = emptySet(),
    val explicitOutsideOthersAlbumIds: Set<String> = emptySet(),
    val hiddenAlbumIds: Set<String> = emptySet(),

    // Gallery-only soft trash (maps item URI string -> trashed epoch millis)
    val galleryTrashEntries: Map<String, Long> = emptyMap(),

    // Custom user-defined collections
    val customCollections: List<CustomCollection> = emptyList(),

    // Optional vault PIN (SHA-256 salted hash stored locally)
    val pinHash: String? = null,
    val pinSalt: String? = null,

    // Optional BYOK Sketch-to-Image cloud fallback (empty = strictly on-device)
    val sketchCloudEndpoint: String = "",
    val sketchCloudApiKey: String = "",
) {
    val hasPinConfigured: Boolean
        get() = !pinHash.isNullOrBlank() && !pinSalt.isNullOrBlank()

    val hasSketchCloudConfigured: Boolean
        get() = com.amoled.gallery.phase2.ByokCloudClient.isConfigured(sketchCloudEndpoint, sketchCloudApiKey)
}

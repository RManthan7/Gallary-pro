package com.amoled.gallery.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.galleryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gallery_settings"
)

/**
 * Lightweight Preferences DataStore persistence for all UI customizations,
 * album pinning/Others drawer/hidden states, gallery-only trash, custom collections,
 * and vault PIN metadata.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val GOOGLE_PHOTOS_BACKUP = booleanPreferencesKey("google_photos_backup")
        val ON_THIS_DAY = booleanPreferencesKey("on_this_day")
        val SHOW_HIDDEN_ALBUMS = booleanPreferencesKey("show_hidden_albums")
        val SECURE_SHARING = booleanPreferencesKey("secure_sharing")
        val CONVERT_HEIF = booleanPreferencesKey("convert_heif_to_jpeg")
        val AUTO_GROUP_FACES_P2 = booleanPreferencesKey("auto_group_faces_p2")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val STARTUP_TAB = stringPreferencesKey("default_startup_tab")
        val CACHE_LIMIT_GB = floatPreferencesKey("cache_limit_gb")
        val ACCENT_HEX = stringPreferencesKey("accent_hex")
        val TRASH_RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        val AUDIO_BALANCE = floatPreferencesKey("audio_balance")
        val MONO_AUDIO = booleanPreferencesKey("mono_audio_enabled")

        val PINNED_ALBUMS = stringSetPreferencesKey("pinned_album_ids")
        val OTHERS_ALBUMS = stringSetPreferencesKey("others_album_ids")
        val EXPLICIT_OUTSIDE_OTHERS_ALBUMS = stringSetPreferencesKey("explicit_outside_others_album_ids")
        val HIDDEN_ALBUMS = stringSetPreferencesKey("hidden_album_ids")
        val TRASH_ENTRIES = stringSetPreferencesKey("gallery_trash_entries")
        val CUSTOM_COLLECTIONS = stringSetPreferencesKey("custom_collections")

        val PIN_HASH = stringPreferencesKey("vault_pin_hash")
        val PIN_SALT = stringPreferencesKey("vault_pin_salt")
        val SKETCH_CLOUD_ENDPOINT = stringPreferencesKey("sketch_cloud_endpoint")
        val SKETCH_CLOUD_API_KEY = stringPreferencesKey("sketch_cloud_api_key")
    }

    val settingsFlow: Flow<GallerySettings> = context.galleryDataStore.data.map { prefs ->
        val trashMap = prefs[Keys.TRASH_ENTRIES]
            .orEmpty()
            .mapNotNull { entry ->
                val idx = entry.lastIndexOf('|')
                if (idx <= 0) null
                else {
                    val uri = entry.substring(0, idx)
                    val ts = entry.substring(idx + 1).toLongOrNull() ?: return@mapNotNull null
                    uri to ts
                }
            }
            .toMap()

        val collections = prefs[Keys.CUSTOM_COLLECTIONS]
            .orEmpty()
            .mapNotNull { CustomCollection.decode(it) }
            .sortedBy { it.name.lowercase() }

        GallerySettings(
            googlePhotosBackupEnabled = prefs[Keys.GOOGLE_PHOTOS_BACKUP] ?: false,
            onThisDayEnabled = prefs[Keys.ON_THIS_DAY] ?: true,
            showHiddenAlbums = prefs[Keys.SHOW_HIDDEN_ALBUMS] ?: false,
            secureSharingEnabled = prefs[Keys.SECURE_SHARING] ?: true,
            convertHeifToJpeg = prefs[Keys.CONVERT_HEIF] ?: true,
            autoGroupFacesAndHdP2 = prefs[Keys.AUTO_GROUP_FACES_P2] ?: false,
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 3).coerceIn(3, 5),
            defaultStartupTab = StartupTab.fromRoute(prefs[Keys.STARTUP_TAB] ?: StartupTab.PHOTOS.route),
            cacheLimitGb = prefs[Keys.CACHE_LIMIT_GB] ?: 2.0f,
            accentHex = prefs[Keys.ACCENT_HEX] ?: "#00F0FF",
            trashRetentionDays = (prefs[Keys.TRASH_RETENTION_DAYS] ?: 30).let {
                if (it in SmartCollectionsEngine.TRASH_RETENTION_OPTIONS) it else 30
            },
            audioBalance = (prefs[Keys.AUDIO_BALANCE] ?: 0f).coerceIn(-1f, 1f),
            monoAudioEnabled = prefs[Keys.MONO_AUDIO] ?: false,
            pinnedAlbumIds = prefs[Keys.PINNED_ALBUMS].orEmpty(),
            othersAlbumIds = prefs[Keys.OTHERS_ALBUMS].orEmpty(),
            explicitOutsideOthersAlbumIds = prefs[Keys.EXPLICIT_OUTSIDE_OTHERS_ALBUMS].orEmpty(),
            hiddenAlbumIds = prefs[Keys.HIDDEN_ALBUMS].orEmpty(),
            galleryTrashEntries = trashMap,
            customCollections = collections,
            pinHash = prefs[Keys.PIN_HASH],
            pinSalt = prefs[Keys.PIN_SALT],
            sketchCloudEndpoint = com.amoled.gallery.phase2.ByokCloudClient.sanitizeEndpoint(
                prefs[Keys.SKETCH_CLOUD_ENDPOINT].orEmpty()
            ),
            sketchCloudApiKey = com.amoled.gallery.phase2.ByokCloudClient.sanitizeApiKey(
                prefs[Keys.SKETCH_CLOUD_API_KEY].orEmpty()
            ),
        )
    }

    suspend fun setGooglePhotosBackup(enabled: Boolean) = update { it[Keys.GOOGLE_PHOTOS_BACKUP] = enabled }
    suspend fun setOnThisDay(enabled: Boolean) = update { it[Keys.ON_THIS_DAY] = enabled }
    suspend fun setShowHiddenAlbums(enabled: Boolean) = update { it[Keys.SHOW_HIDDEN_ALBUMS] = enabled }
    suspend fun setSecureSharing(enabled: Boolean) = update { it[Keys.SECURE_SHARING] = enabled }
    suspend fun setConvertHeif(enabled: Boolean) = update { it[Keys.CONVERT_HEIF] = enabled }
    suspend fun setAutoGroupFacesP2(enabled: Boolean) = update { it[Keys.AUTO_GROUP_FACES_P2] = enabled }
    suspend fun setGridColumns(columns: Int) = update { it[Keys.GRID_COLUMNS] = columns.coerceIn(3, 5) }
    suspend fun setDefaultStartupTab(tab: StartupTab) = update { it[Keys.STARTUP_TAB] = tab.route }
    suspend fun setCacheLimitGb(limitGb: Float) = update { it[Keys.CACHE_LIMIT_GB] = limitGb.coerceIn(0.5f, 8.0f) }
    suspend fun setAccentHex(hex: String) = update { it[Keys.ACCENT_HEX] = hex.trim().uppercase() }
    suspend fun setTrashRetentionDays(days: Int) = update {
        it[Keys.TRASH_RETENTION_DAYS] = if (days in SmartCollectionsEngine.TRASH_RETENTION_OPTIONS) days else 30
    }
    suspend fun setAudioBalance(balance: Float) = update { it[Keys.AUDIO_BALANCE] = balance.coerceIn(-1f, 1f) }
    suspend fun setMonoAudioEnabled(enabled: Boolean) = update { it[Keys.MONO_AUDIO] = enabled }

    suspend fun toggleAlbumPinned(bucketId: String) = update { prefs ->
        val current = prefs[Keys.PINNED_ALBUMS].orEmpty().toMutableSet()
        if (!current.add(bucketId)) {
            current.remove(bucketId)
        } else {
            // Pinning promotes the folder out of Others explicitly
            val others = prefs[Keys.OTHERS_ALBUMS].orEmpty().toMutableSet()
            others.remove(bucketId)
            prefs[Keys.OTHERS_ALBUMS] = others
        }
        prefs[Keys.PINNED_ALBUMS] = current
    }

    /**
     * Explicitly moves a folder into Others or outside to Main Albums,
     * persisting the user override cleanly across app restarts.
     */
    suspend fun setAlbumInOthers(bucketId: String, inOthers: Boolean) = update { prefs ->
        val inOthersSet = prefs[Keys.OTHERS_ALBUMS].orEmpty().toMutableSet()
        val outsideSet = prefs[Keys.EXPLICIT_OUTSIDE_OTHERS_ALBUMS].orEmpty().toMutableSet()
        if (inOthers) {
            inOthersSet.add(bucketId)
            outsideSet.remove(bucketId)
            // Ensure moving a pinned folder into Others also unpins it immediately
            val pinned = prefs[Keys.PINNED_ALBUMS].orEmpty().toMutableSet()
            if (pinned.remove(bucketId)) prefs[Keys.PINNED_ALBUMS] = pinned
        } else {
            inOthersSet.remove(bucketId)
            outsideSet.add(bucketId)
        }
        prefs[Keys.OTHERS_ALBUMS] = inOthersSet
        prefs[Keys.EXPLICIT_OUTSIDE_OTHERS_ALBUMS] = outsideSet
    }

    suspend fun resetAlbumGroupingOverrides() = update { prefs ->
        prefs.remove(Keys.OTHERS_ALBUMS)
        prefs.remove(Keys.EXPLICIT_OUTSIDE_OTHERS_ALBUMS)
    }

    /**
     * Gallery-only Hide/Unhide. Leaves device storage and .nomedia completely untouched.
     */
    suspend fun setAlbumHidden(bucketId: String, hidden: Boolean) = update { prefs ->
        val current = prefs[Keys.HIDDEN_ALBUMS].orEmpty().toMutableSet()
        if (hidden) current.add(bucketId) else current.remove(bucketId)
        prefs[Keys.HIDDEN_ALBUMS] = current
    }

    suspend fun moveItemsToTrash(uriStrings: Collection<String>, nowMs: Long = System.currentTimeMillis()) = update { prefs ->
        val current = prefs[Keys.TRASH_ENTRIES].orEmpty()
            .filterNot { entry -> uriStrings.any { entry.startsWith("$it|") } }
            .toMutableSet()
        uriStrings.forEach { current.add("$it|$nowMs") }
        prefs[Keys.TRASH_ENTRIES] = current
    }

    suspend fun restoreItemsFromTrash(uriStrings: Collection<String>) = update { prefs ->
        val current = prefs[Keys.TRASH_ENTRIES].orEmpty()
            .filterNot { entry -> uriStrings.any { entry.startsWith("$it|") } }
            .toSet()
        prefs[Keys.TRASH_ENTRIES] = current
    }

    suspend fun clearTrashEntries() = update { prefs ->
        prefs[Keys.TRASH_ENTRIES] = emptySet()
    }

    suspend fun addCustomCollection(name: String, keyword: String = "") = update { prefs ->
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return@update
        val item = CustomCollection(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = trimmedName,
            keyword = keyword.trim().ifEmpty { trimmedName }
        )
        val current = prefs[Keys.CUSTOM_COLLECTIONS].orEmpty().toMutableSet()
        current.add(item.encode())
        prefs[Keys.CUSTOM_COLLECTIONS] = current
    }

    suspend fun removeCustomCollection(collectionId: String) = update { prefs ->
        val current = prefs[Keys.CUSTOM_COLLECTIONS].orEmpty()
            .filterNot { it.startsWith("$collectionId\t") }
            .toSet()
        prefs[Keys.CUSTOM_COLLECTIONS] = current
    }

    suspend fun saveVaultPin(hash: String, salt: String) = update { prefs ->
        prefs[Keys.PIN_HASH] = hash
        prefs[Keys.PIN_SALT] = salt
    }

    suspend fun clearVaultPin() = update { prefs ->
        prefs.remove(Keys.PIN_HASH)
        prefs.remove(Keys.PIN_SALT)
    }

    suspend fun saveSketchCloudConfig(endpoint: String, apiKey: String) = update { prefs ->
        prefs[Keys.SKETCH_CLOUD_ENDPOINT] = com.amoled.gallery.phase2.ByokCloudClient.sanitizeEndpoint(endpoint)
        prefs[Keys.SKETCH_CLOUD_API_KEY] = com.amoled.gallery.phase2.ByokCloudClient.sanitizeApiKey(apiKey)
    }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.galleryDataStore.edit { block(it) }
    }
}

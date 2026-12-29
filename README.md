# AMOLED Gallery (Phase 1)

Native Android Gallery app built with **Kotlin + Jetpack Compose + Material 3**, matching the dark AMOLED Stitch UI design reference (`#131313` surface, `#00F0FF` primary cyan accents) and configured for lightweight **GitHub Actions APK builds**.

## Folder Structure

```text
amoled-gallery/
├── .github/workflows/build-apk.yml       # CI workflow: unit tests + debug/release APK artifacts
├── build.gradle.kts                      # Root Gradle plugin setup
├── settings.gradle.kts                   # Single :app module configuration
├── gradle.properties                     # Light memory/build flags (-Xmx2048m, caching, parallel)
├── gradle/libs.versions.toml             # Version catalog (no heavy ML deps in Phase 1)
└── app/
    ├── build.gradle.kts                  # Compose, Coil+Video, DataStore, Biometric, ExifInterface
    ├── proguard-rules.pro                # Keeps Phase 2 interfaces intact
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml       # Scoped media permissions (API 26–35) + FileProvider
        │   ├── res/                      # AMOLED launch theme, colors, adaptive icon, file_paths.xml
        │   └── java/com/amoled/gallery/
        │       ├── GalleryApp.kt         # Repositories + Coil disk/memory cache & VideoFrameDecoder
        │       ├── MainActivity.kt       # App shell, permission flow, PIN/Biometric gate, navigation
        │       ├── data/
        │       │   ├── MediaModels.kt            # MediaItem, MediaDateGroup, AlbumFolder, CustomCollection
        │       │   ├── GallerySettings.kt        # Persistent UI customization state
        │       │   ├── SettingsRepository.kt     # Preferences DataStore persistence
        │       │   ├── MediaStoreRepository.kt   # MediaStore photo/video queries + date grouping
        │       │   └── SmartCollectionsEngine.kt # Collages, Selfies, Portrait, HD & 4K Video, Trash
        │       ├── util/
        │       │   ├── VaultSecurityHelper.kt    # Salted SHA-256 PIN + BiometricPrompt
        │       │   ├── MediaShareHelper.kt       # HEIF-to-JPEG converter + EXIF-stripping SecureShare
        │       │   ├── MediaEditorExporter.kt    # Image composite export + lossless MediaMuxer Trim
        │       │   └── CacheManager.kt           # Disk cache size readout & clear helper
        │       ├── phase2/                       # Clean Phase 2 ML stub interfaces (zero heavy deps)
        │       │   ├── Phase2Result.kt
        │       │   ├── FaceGroupingEngine.kt
        │       │   ├── StickerExtractor.kt
        │       │   ├── BackgroundRemover.kt
        │       │   ├── ObjectEraser.kt
        │       │   └── Phase2Registry.kt
        │       └── ui/
        │           ├── theme/                    # Color.kt, Type.kt, Theme.kt (exact code.html tokens)
        │           ├── GalleryViewModel.kt       # Unified reactive state & actions
        │           ├── components/GalleryComponents.kt
        │           ├── screens/
        │           │   ├── PhotosScreen.kt
        │           │   ├── AlbumsScreen.kt
        │           │   ├── MemoriesScreen.kt
        │           │   ├── CollectionDetailScreen.kt
        │           │   └── SettingsScreen.kt
        │           └── editor/
        │               ├── EditorState.kt
        │               └── EditorScreen.kt
        └── test/java/com/amoled/gallery/data/
            └── SmartCollectionsEngineTest.kt
```

## Phase 1 Features Included

- **AMOLED Design Shell**: `#131313` surface, `#00F0FF` primary cyan accent, floating pill bottom nav (`Photos`, `Albums`, `Memories`), expandable inline search bar, multi-select mode, and full-screen `Editor` + `Settings`.
- **Photos**: Real `MediaStore` photo & video loading (Android 8–15), `All` / `Camera` filter pills, date grouping (`Today`, `Yesterday`, formatted dates), dynamic grid column count (`3`/`4`/`5`), multi-select action bar (Select All, Edit, Secure Share, Move to Trash), inline search.
- **Albums**: Pinned folders, regular folders, customizable **Others** drawer (checkboxes persist which folders stay outside vs move into Others), and **gallery-only Hide/Unhide** (never alters disk folders or `.nomedia`) protected by **PIN + BiometricPrompt**.
- **Memories & Smart Collections**: `Collages`, `Selfies`, `Portrait`, `HD & 4K Video`, `Trash` (30-day countdown, Restore & Empty), `On this day`, plus add/remove **Custom Collections** with keyword matching.
- **Editor**: Non-destructive `Crop` (presets + rotate 90° + flip H), `Adjust` (7 filter presets + brightness/contrast/color/warmth sliders), `Text` (font, size, color, draggable), `Draw` (Pen/Marker/Neon, color swatches, width, undo, clear), and lossless video `Trim` (`MediaExtractor` + `MediaMuxer`).
- **Settings**: `Google Photos backup` hook, `On this day`, `View hidden albums (PIN/Bio)`, `Set/Change Vault PIN`, `Secure sharing` (EXIF GPS/device stripping), `Convert HEIF before sending`, `Auto-group Faces & HD (P2)` toggle, `Grid columns` (`3`/`4`/`5`), `Default startup tab`, and `Cache limit` (`0.5`–`4.0 GB`) + Clear Cache.

## Mobile Back Navigation Stack

Android system/gesture Back never exits abruptly:
1. Closes any open modal/dialog first (PIN dialog, Media Info, Discard confirmation).
2. Closes inline **Search** bar if open.
3. Exits **Multi-select** mode if active.
4. From **Editor**: prompts **"Discard unsaved edits?"** if dirty, then returns to **Viewer** (or the screen that opened it).
5. From **Viewer** / **Settings** / **Collection Detail**: returns to the exact previous grid/tab that opened it.
6. From **Albums** / **Memories**: switches to **Photos** tab.
7. From root **Photos**: requires double-back within 2s (`"Press back again to exit"`).

## Phase 2 On-Device Features (Implemented, Lightweight Footprint)

Uses thin unbundled Play Services ML Kit clients (`play-services-mlkit-face-detection`, `play-services-mlkit-subject-segmentation`) paired with pure-Kotlin offline fallbacks — adding only ~1 MB to the debug APK with zero oversized native blobs:
- **People & Faces grouping** (`MlKitFaceGroupingEngine`): ML Kit detection + offline `android.media.FaceDetector` fallback, perceptual face descriptor clustering, saved circular avatar crops, tap to view photos, long-press to rename, persisted locally, wired to **Auto-group Faces & HD (P2)** toggle in Settings.
- **Long-press Copy Sticker** (`OnDeviceStickerExtractor`): Long-press a photo (or tap **Copy Sticker**) in the Editor to lift the subject into a trimmed transparent PNG, copy to clipboard via `FileProvider`, or share directly.
- **Remove BG** (`OnDeviceBackgroundRemover`): Before/After transparency checkerboard preview, apply to Editor canvas (alpha-preserving PNG export), or save transparent PNG directly to `Pictures/AMOLED Gallery/`.
- **Smart Object Erase** (`InpaintingObjectEraser`): Dedicated **Erase** brush mask tool in Editor with pure-Kotlin iterative boundary-diffusion inpainting and Undo support.

## Building APKs with GitHub Actions

Push this folder to a GitHub repository. The workflow in `.github/workflows/build-apk.yml` will automatically:
1. Run `testDebugUnitTest`
2. Build `assembleDebug` (or `assembleRelease` via `workflow_dispatch`)
3. Upload the `.apk` artifact under **Actions → Artifacts**.

To enable **signed release APKs**, add these repository secrets in GitHub:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Local Build

```bash
./gradlew assembleDebug
```

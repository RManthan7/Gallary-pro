# Keep Phase 2 plugin interfaces intact for reflection/future modules
-keep interface com.amoled.gallery.phase2.** { *; }
-keep class com.amoled.gallery.phase2.** { *; }

# Keep ExifInterface & Biometric references
-keep class androidx.exifinterface.media.ExifInterface { *; }
-keep class androidx.biometric.** { *; }

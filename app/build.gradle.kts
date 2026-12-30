import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.amoled.gallery"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.amoled.gallery"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0-phase1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.create("ciRelease") {
                    storeFile = file(keystorePath)
                    storePassword = System.getenv("KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("KEY_ALIAS")
                    keyPassword = System.getenv("KEY_PASSWORD")
                }
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // Keep TFLite models uncompressed for zero-copy mmap inference
        noCompress += "tflite"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Build-time download of real on-device neural TFLite models (keeps Git repo clean & CI green)
val aiModels = mapOf(
    "mobilefacenet.tflite" to "https://raw.githubusercontent.com/MCarlomagno/FaceRecognitionAuth/master/assets/mobilefacenet.tflite",
    "selfie_segmenter.tflite" to "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_segmenter/float16/latest/selfie_segmenter.tflite",
    "deeplab_v3.tflite" to "https://storage.googleapis.com/mediapipe-models/image_segmenter/deeplab_v3/float32/1/deeplab_v3.tflite",
)

val modelsDir = layout.projectDirectory.dir("src/main/assets/models")

val downloadAiModels by tasks.registering {
    group = "ai"
    description = "Downloads MobileFaceNet, Selfie Segmenter, and DeepLab-v3 TFLite models for bundling"
    outputs.dir(modelsDir)
    doLast {
        val dir = modelsDir.asFile
        if (!dir.exists()) dir.mkdirs()
        aiModels.forEach { (fileName, urlStr) ->
            val target = dir.resolve(fileName)
            if (target.exists() && target.length() > 50_000L) {
                logger.lifecycle("AI model cached: $fileName (${target.length() / 1024} KB)")
                return@forEach
            }
            var success = false
            var lastErr: Throwable? = null
            for (attempt in 1..2) {
                try {
                    val tmp = dir.resolve("$fileName.part")
                    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 20_000
                        readTimeout = 60_000
                        setRequestProperty("User-Agent", "Gallary-Gradle-Build/1.0")
                    }
                    conn.inputStream.use { input ->
                        FileOutputStream(tmp).use { output ->
                            input.copyTo(output)
                        }
                    }
                    conn.disconnect()
                    if (tmp.length() > 50_000L) {
                        if (target.exists()) target.delete()
                        tmp.renameTo(target)
                        logger.lifecycle("Downloaded AI model: $fileName (${target.length() / 1024} KB)")
                        success = true
                        break
                    } else {
                        tmp.delete()
                    }
                } catch (e: Throwable) {
                    lastErr = e
                }
            }
            if (!success) {
                logger.warn("Could not download $fileName (${lastErr?.message}); runtime fallback remains active.")
            }
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(downloadAiModels)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Room database for persistent neural face embeddings & scan tracking
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Real on-device TensorFlow Lite runtime for MobileFaceNet + Selfie/DeepLab-v3 segmentation
    implementation(libs.tensorflow.lite)

    // Thin Play Services ML Kit clients (face detection/landmarks, OCR, doc scanner, subject seg)
    implementation(libs.play.services.mlkit.face.detection)
    implementation(libs.play.services.mlkit.subject.segmentation)
    implementation(libs.play.services.mlkit.text.recognition)
    implementation(libs.play.services.mlkit.document.scanner)
    implementation(libs.mlkit.image.labeling)

    implementation(libs.coil.compose)
    implementation(libs.coil.video)

    // Media3 / ExoPlayer + Jellyfin FFmpeg software decoder fallback (AC3, E-AC3, DTS, TrueHD, Opus, FLAC, etc.)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.jellyfin.media3.ffmpeg)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

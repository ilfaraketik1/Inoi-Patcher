import com.android.build.gradle.tasks.MergeSourceSetFolders
import org.gradle.api.tasks.Copy
import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val releaseStorePath = System.getenv("KEYSTORE_PATH")
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")
val hasReleaseSigning =
    !releaseStorePath.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank() &&
        File(releaseStorePath).exists()

android {
    namespace = "com.driver.patcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.driver.patcher"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        ndk {
            abiFilters.add("arm64-v8a")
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
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = File(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

val nativeBinariesSrc =
    rootProject.layout.projectDirectory.dir("../bin/Android/aarch64").asFile
val jniLibsRoot = layout.buildDirectory.dir("generated/jniLibs")
val nativeBinariesDst = layout.buildDirectory.dir("generated/jniLibs/arm64-v8a")

val nativeBinaryRenames = mapOf(
    "extract.erofs" to "libextract_erofs.so",
    "mkfs.erofs" to "libmkfs_erofs.so",
    "mke2fs" to "libmke2fs.so",
    "e2fsdroid" to "libe2fsdroid.so",
    "img2simg" to "libimg2simg.so",
    "e2fsck" to "libe2fsck.so",
    "resize2fs" to "libresize2fs.so",
    "tune2fs" to "libtune2fs.so",
)

val prepareNativeBinaries = tasks.register<Copy>("prepareNativeBinaries") {
    from(nativeBinariesSrc) {
        for ((src, dst) in nativeBinaryRenames) {
            if (nativeBinariesSrc.resolve(src).exists()) {
                include(src)
                rename(src, dst)
            }
        }
    }
    into(nativeBinariesDst)
}

android.sourceSets.getByName("main").jniLibs.srcDirs(jniLibsRoot)

tasks.withType<MergeSourceSetFolders>().configureEach {
    dependsOn(prepareNativeBinaries)
}

import java.io.FileInputStream
import java.security.KeyStore

fun signingAlias(storeFile: File): String {
    val keyStore = KeyStore.getInstance("PKCS12")
    FileInputStream(storeFile).use { keyStore.load(it, CharArray(0)) }
    return keyStore.aliases().nextElement()
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.xiaowei.player"
    compileSdk = 37

    ndkVersion = "30.0.14904198"

    val releaseBuild = gradle.startParameter.taskNames.any { it.lowercase().contains("release") }

    defaultConfig {
        applicationId = "com.xiaowei.player"
        minSdk = 23
        targetSdk = 37
        versionCode = 39
        versionName = "3.5.0"
        vectorDrawables { useSupportLibrary = true }

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++11"
                arguments += "-DCMAKE_SUPPRESS_REGENERATION=TRUE"
            }
        }

        ndk {
            abiFilters += if (releaseBuild) {
                listOf("arm64-v8a", "armeabi-v7a")
            } else {
                listOf("arm64-v8a")
            }
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    signingConfigs {
        create("xiaowei") {
            storeFile = file("xiaowei-signing.p12")
            storePassword = ""
            storeType = "PKCS12"
            keyAlias = signingAlias(storeFile as File)
            keyPassword = ""
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isDebuggable = true
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "鼠音测试版"
            signingConfig = signingConfigs.getByName("xiaowei")
        }
        release {
            signingConfig = signingConfigs.getByName("xiaowei")
            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            manifestPlaceholders["appLabel"] = "@string/app_name"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.addAll(
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
                "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
                "-opt-in=androidx.compose.animation.ExperimentalAnimationApi"
            )
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"

            excludes += "/kotlin/**"
            excludes += "/okhttp3/**"
            excludes += "/DebugProbesKt.bin"
            excludes += "/META-INF/versions/9/previous-compilation-data.bin"
            excludes += "/kotlin-tooling-metadata.json"
        }

    }
    sourceSets {
        getByName("main") {
            kotlin.srcDirs("src/main/kotlin")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.coil.compose)
    implementation(libs.mp3agic)


    compileOnly(libs.checker.qual)

    implementation(libs.okhttp)
    implementation(libs.backdrop)
    implementation(libs.material.kolor)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.haze)
    implementation(files("libs/sharedview-kit-1.0.0.5.aar"))

    debugImplementation(libs.androidx.ui.tooling)
}

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.devtools.ksp)
    alias(libs.plugins.google.hilt.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kover)
}

android {
    // namespace stays com.tazztone.losslesscut: it is the Kotlin/Java package of every source
    // file, and renaming it would churn all ~150 files (plus imports, Konsist package rules and
    // the detekt baseline) for zero user-visible benefit.
    namespace = "com.tazztone.losslesscut"
    compileSdk = libs.versions.compileSdk.get().toInt()

    // Built-in Kotlin support in AGP 9.0+
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    signingConfigs {
        create("release") {
            storeFile = project.findProperty("storeFile")?.toString()?.takeIf { it.isNotEmpty() }?.let { file(it) }
            storePassword = (project.findProperty("storePassword")?.toString()
                ?: System.getenv("ANDROID_KEYSTORE_PASSWORD"))
            keyAlias = (project.findProperty("keyAlias")?.toString()
                ?: System.getenv("ANDROID_KEY_ALIAS"))
            keyPassword = (project.findProperty("keyPassword")?.toString()
                ?: System.getenv("ANDROID_KEY_PASSWORD"))
        }
    }

    defaultConfig {
        // applicationId is the identity Android shows in App info and uses for install, data and
        // permissions. It is deliberately decoupled from `namespace` above so this fork is its own
        // app rather than a build that collides with upstream tazztone's package. Changing it means
        // existing installs are a different app: sessions, preferences and folder grants do not
        // carry over, so the old build must be uninstalled.
        applicationId = "com.pandipper.losslesscut"
        minSdk = 29
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = project.findProperty("versionCode")?.toString()?.toInt() ?: 1
        versionName = project.findProperty("versionName")?.toString() ?: "debug-dev"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        // The only deployment target is an arm64 phone. Shipping every ABI put four native copies
        // of the same libraries into the APK and slowed install; restricting to arm64-v8a is the
        // single largest size and startup win available here.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") {
            // Shrink debug too: unshrunk, the dex alone was 42 MB across 23 files, and installing
            // that on the test phone dominated every iteration. Hilt/KSP/Compose codegen all emit
            // the keep rules their generated code needs, so shrinking is safe now that the release
            // build has proven the rule set; if this ever breaks a debug-only path the flanking
            // release build still tells us whether it is R8 or the code.
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }



    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = System.getProperty("test.maxHeapSize", "1024m")
}

dependencies {
    runtimeOnly(project(":engine"))
    implementation(project(":core:data"))
    implementation(project(":core:domain"))
    
    implementation(libs.google.material)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Charts on the dashboard: Vico's M3 Compose module draws the bar/line/column figures that
    // would otherwise be a lot of hand-rolled Canvas code.
    implementation(libs.vico.compose.m3)

    // Media3
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(testFixtures(project(":core:domain")))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.konsist)
    testImplementation(libs.mockk.android)
    testImplementation(libs.hilt.android.testing)
    debugImplementation(libs.androidx.fragment.testing)
    kspTest(libs.hilt.compiler)
    androidTestImplementation(libs.androidx.fragment.testing)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

val releaseKeystore = providers.gradleProperty("KVIETA_KEYSTORE_PATH").map { rootProject.file(it) }
val releaseStorePassword = providers.gradleProperty("KVIETA_KEYSTORE_PASSWORD")
val releaseKeyAlias = providers.gradleProperty("KVIETA_KEY_ALIAS")
val releaseKeyPassword = providers.gradleProperty("KVIETA_KEY_PASSWORD")

android {
    namespace = "com.kvieta.companion"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kvieta.companion"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "1.0.0-alpha1.4"
    }
    signingConfigs {
        create("release") {
            storeFile = releaseKeystore.orNull
            storePassword = releaseStorePassword.orNull
            keyAlias = releaseKeyAlias.orNull
            keyPassword = releaseKeyPassword.orNull
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = true
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val verifyReleaseSigning by tasks.registering {
    doLast {
        check(releaseKeystore.orNull?.isFile == true &&
            !releaseStorePassword.orNull.isNullOrBlank() &&
            !releaseKeyAlias.orNull.isNullOrBlank() &&
            !releaseKeyPassword.orNull.isNullOrBlank()
        ) { "Provide the existing release keystore and all KVIETA release signing properties." }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(verifyReleaseSigning)
}

// The production Firebase registration belongs to the release application ID.
val debugFirebaseConfig = layout.projectDirectory.file("src/debug/google-services.json")
tasks.matching { it.name == "processDebugGoogleServices" }.configureEach {
    onlyIf("A Firebase configuration for the debug application is available") {
        debugFirebaseConfig.asFile.isFile
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.3")
    implementation("androidx.work:work-runtime-ktx:2.10.3")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation(platform("com.google.firebase:firebase-bom:33.10.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation(platform("androidx.compose:compose-bom:2025.08.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.08.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

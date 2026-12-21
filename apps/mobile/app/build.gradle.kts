plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}

val uploadKeystore = System.getenv("SLIDING_TASKS_UPLOAD_KEYSTORE")
val uploadStorePassword = System.getenv("SLIDING_TASKS_UPLOAD_STORE_PASSWORD")
val uploadKeyPassword = System.getenv("SLIDING_TASKS_UPLOAD_KEY_PASSWORD")
val uploadKeyAlias = System.getenv("SLIDING_TASKS_UPLOAD_KEY_ALIAS")
val hasUploadSigning = listOf(
    uploadKeystore,
    uploadStorePassword,
    uploadKeyPassword,
    uploadKeyAlias,
).all { !it.isNullOrBlank() }
val signFirebaseApk = System.getenv("SLIDING_TASKS_SIGN_FIREBASE_APK") == "true"
check(!signFirebaseApk || hasUploadSigning) {
    "Firebase APK signing requires all SLIDING_TASKS_UPLOAD_* signing settings."
}

android {
    namespace = "org.wastingnotime.slidingtasks"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.wastingnotime.slidingtasks"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "0.3.7"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("en", "pt-rBR")
    }

    signingConfigs {
        if (hasUploadSigning) {
            create("playUpload") {
                storeFile = file(requireNotNull(uploadKeystore))
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (signFirebaseApk) {
                signingConfig = signingConfigs.getByName("playUpload")
            }
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasUploadSigning) {
                signingConfig = signingConfigs.getByName("playUpload")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.documentfile:documentfile:1.1.0")

    debugImplementation(platform("com.google.firebase:firebase-bom:34.19.0"))
    debugImplementation("com.google.firebase:firebase-crashlytics")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-intents:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.register("verifyReleaseWithoutCrashlytics") {
    group = "verification"
    description = "Reject Crashlytics dependencies in the Play release bundle."

    doLast {
        val crashlyticsModules = configurations.getByName("releaseRuntimeClasspath")
            .incoming.resolutionResult.allComponents
            .mapNotNull { it.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier }
            .filter { it.group == "com.google.firebase" && it.module.startsWith("firebase-crashlytics") }

        check(crashlyticsModules.isEmpty()) {
            "Play release must not include Crashlytics: ${crashlyticsModules.joinToString()}"
        }
    }
}

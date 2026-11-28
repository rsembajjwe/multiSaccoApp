plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
    id("com.google.gms.google-services")
}

android {
    val releaseStoreFilePath = providers.gradleProperty("TEREKA_MEMBER_UPLOAD_STORE_FILE").orNull
        ?: System.getenv("TEREKA_MEMBER_UPLOAD_STORE_FILE")
    val releaseStorePassword = providers.gradleProperty("TEREKA_MEMBER_UPLOAD_STORE_PASSWORD").orNull
        ?: System.getenv("TEREKA_MEMBER_UPLOAD_STORE_PASSWORD")
    val releaseKeyAlias = providers.gradleProperty("TEREKA_MEMBER_UPLOAD_KEY_ALIAS").orNull
        ?: System.getenv("TEREKA_MEMBER_UPLOAD_KEY_ALIAS")
    val releaseKeyPassword = providers.gradleProperty("TEREKA_MEMBER_UPLOAD_KEY_PASSWORD").orNull
        ?: System.getenv("TEREKA_MEMBER_UPLOAD_KEY_PASSWORD")
    val hasReleaseSigning = listOf(
        releaseStoreFilePath,
        releaseStorePassword,
        releaseKeyAlias,
        releaseKeyPassword,
    ).all { !it.isNullOrBlank() }
    val releaseRequested = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
    if (releaseRequested && !hasReleaseSigning) {
        throw org.gradle.api.GradleException(
            "Member release signing is required. Configure all TEREKA_MEMBER_UPLOAD_* variables; debug signing is forbidden for release builds."
        )
    }

    namespace = "com.methaltech.sacco_member_app"
    packaging {
        resources {
            // androidx.annotation and androidx.annotation-jvm both ship identical
            // META-INF license files, which breaks mergeDebugJavaResource. Drop the
            // duplicates here. IMPORTANT: do not also list any of these in
            // pickFirsts -- a path present in both excludes and pickFirsts is
            // contradictory and AGP 9 then applies neither action, so the duplicate
            // resurfaces as a "2 files found" merge failure.
            excludes += setOf(
                // Both leading-slash and no-slash forms, so the match is anchor-agnostic.
                "/META-INF/androidx/annotation/**",
                "META-INF/androidx/annotation/**",
                "/META-INF/androidx/**/LICENSE.txt",
                "META-INF/androidx/**/LICENSE.txt",
                "/META-INF/androidx/**/LICENSE-*.txt",
                "META-INF/androidx/**/LICENSE-*.txt",
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE",
                "/META-INF/LICENSE.txt",
                "/META-INF/LICENSE.md",
                "/META-INF/NOTICE",
                "/META-INF/NOTICE.txt",
                "/META-INF/NOTICE.md",
            )
        }
    }
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        // TODO: Specify your own unique Application ID (https://developer.android.com/studio/build/application-id.html).
        applicationId = "com.methaltech.sacco_member_app"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion  // Firebase requires API 23+
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        create("release") {
            if (!releaseStoreFilePath.isNullOrBlank()) {
                storeFile = file(releaseStoreFilePath)
            }
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

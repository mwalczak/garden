plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.mwalczak.garden"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.mwalczak.garden"
        // Android 9: the first with ImageDecoder, which reads every photo format phones make and turns it upright.
        minSdk = 28
        targetSdk = 36
        // Builds from GitHub Actions are numbered (release build-12 has versionCode 12), so the app can tell when a
        // newer one is out. Local builds have BUILD 0 and never update themselves.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = maxOf(build, 1)
        buildConfigField("int", "BUILD", "$build")
        versionName = "1.$build"
        buildConfigField("String", "API_URL", "\"${providers.gradleProperty("apiUrl").getOrElse("https://garden-api.walczaki.com")}\"")
        buildConfigField("String", "WEB_URL", "\"https://garden.walczaki.com\"")
    }

    signingConfigs {
        // The release key is made once and kept on the server (see .github/workflows/android.yml): updates install only
        // over an app signed with the same key, and Google signs people in only to an app signed with it.
        System.getenv("ANDROID_KEYSTORE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = "garden"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        localeFilters += "pl"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Draws real pixels, so tests can look at the screens; pictures go to build/screenshots.
            test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            test.maxHeapSize = "2g"
            // A mirror for Android's jars, for when Maven Central limits this address.
            System.getenv("ROBOLECTRIC_REPO_URL")?.let { test.systemProperty("robolectric.dependency.repo.url", it) }
        }
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    // The day a photo was taken.
    implementation(libs.exif)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    // Sending photos later, when there is no signal in the garden.
    implementation(libs.work)
    // Sign-in with Google.
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)
    // The report form opens in the browser, where Google lets people sign in.
    implementation(libs.browser)

    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
}

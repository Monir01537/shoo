plugins { id("com.android.application") }

android {
    namespace = "app.shoo"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.shoo"
        minSdk = 26 // Android 8. Android 10 is API 29.
        targetSdk = 34
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0.$versionCode"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val keystore = System.getenv("SHOO_KEYSTORE")?.let(::file)?.takeIf { it.isFile }
    if (keystore != null) {
        signingConfigs.create("shoo") {
            storeFile = keystore
            storePassword = System.getenv("SHOO_KEYSTORE_PASSWORD")
            keyAlias = "shoo"
            keyPassword = System.getenv("SHOO_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("shoo") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    androidResources { noCompress += "bin" }
    lint { checkReleaseBuilds = false }
}

dependencies {
    // Runs Shoo's scripts before a page's own code. Everything else is plain Android, to stay small.
    implementation("androidx.webkit:webkit:1.12.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.razbig.addsplayer"
    compileSdk = 36

    // Обов'язково!
    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.razbig.addsplayer"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.100"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Зчитування local.properties
        val localProperties = Properties()
        val localPropertiesFile = rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            localPropertiesFile.inputStream().use { localProperties.load(it) }
        }

        val serverUrl = localProperties.getProperty("server.url") ?: ""
        val apiLogin = localProperties.getProperty("api.login") ?: ""
        val apiPassword = localProperties.getProperty("api.password") ?: ""
        val posId = localProperties.getProperty("pos.id") ?: ""
        val updateServerUrl = localProperties.getProperty("server.UpdateUrl") ?: ""
        val monitoringServerUrl = localProperties.getProperty("server.MonitoringUrl") ?: ""
        val playlistTypesUrl = localProperties.getProperty("server.PlaylistTypes") ?: ""

        buildConfigField("String", "DEFAULT_SERVER", "\"$serverUrl\"")
        buildConfigField("String", "DEFAULT_LOGIN", "\"$apiLogin\"")
        buildConfigField("String", "DEFAULT_PASSWORD", "\"$apiPassword\"")
        buildConfigField("String", "DEFAULT_POS_ID", "\"$posId\"")
        buildConfigField("String", "DEFAULT_UPDATE_SERVER", "\"$updateServerUrl\"")
        buildConfigField("String", "DEFAULT_MONITORING_SERVER", "\"$monitoringServerUrl\"")
        buildConfigField("String", "DEFAULT_PLAYLIST_TYPES_SERVER", "\"$playlistTypesUrl\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(libs.material)
    implementation("ru.solrudev.ackpine:ackpine-core:0.27.0")
    implementation("ru.solrudev.ackpine:ackpine-ktx:0.27.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}
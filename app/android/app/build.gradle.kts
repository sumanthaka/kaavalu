import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val local = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "app.homecctv"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.homecctv"
        minSdk = 26
        targetSdk = 35
        // Every build gets a higher version (minutes since 1970), so in-app updates
        // always see the newest build as newer.
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        versionCode = (now.toEpochSecond() / 60).toInt()
        versionName = now.format(DateTimeFormatter.ofPattern("yyyy.MM.dd-HHmm"))
    }
    // Release signing key, kept outside git. In local.properties:
    //   signing.store=/path/to/kaavalu-release.jks
    //   signing.password=...
    // Updates only install over an app signed with the same key: back it up.
    signingConfigs {
        local.getProperty("signing.store")?.let { store ->
            create("release") {
                storeFile = file(store)
                storePassword = local.getProperty("signing.password")
                keyAlias = local.getProperty("signing.alias") ?: "kaavalu"
                keyPassword = local.getProperty("signing.password")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(files("libs/tsbridge.aar"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
}

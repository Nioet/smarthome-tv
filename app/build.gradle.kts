plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "de.oettlin.smarthometv"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.oettlin.smarthometv"
        minSdk = 28
        targetSdk = 35
        versionCode = 10
        versionName = "0.7.3"
    }

    buildTypes {
        release {
            // Kein Minify: HAP-Java/Netty nutzen Reflection.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
        resources {
            // Netty, BouncyCastle & Co. bringen doppelte META-INF-Dateien mit
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/io.netty.versions.properties",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.compose.material:material-icons-extended")
    // QR-Code für die Home-Connect-Anmeldung am Handy
    implementation("com.google.zxing:core:3.5.3")
    // WebSocket für Tibber Pulse (Live-Werte)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("dev.mobile:dadb:1.2.10")

    // HomeKit Accessory Protocol (Brücke für Apple Home).
    // Falls Gradle die Version nicht findet: neueste 2.0.x von Maven Central nehmen.
    implementation("io.github.hap-java:hap:2.0.7") {
        // djb.Curve25519 steckt identisch auch in ecc-25519-java (bringt HAP-Java ebenfalls mit)
        exclude(group = "org.zeromq", module = "curve25519-java")
        // org.glassfish:javax.json enthält die API schon selbst
        exclude(group = "javax.json", module = "javax.json-api")
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "it.trenilive"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.ritardotreni"
        minSdk = 26
        targetSdk = 36
        versionCode = 54
        versionName = "0.54"
    }

    signingConfigs {
        create("release") {
            // Credentials live in ~/.gradle/gradle.properties, outside the repository.
            if (project.hasProperty("ritardoStoreFile")) {
                storeFile = file(project.property("ritardoStoreFile") as String)
                storePassword = project.property("ritardoStorePassword") as String
                keyAlias = project.property("ritardoKeyAlias") as String
                keyPassword = project.property("ritardoKeyPassword") as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // Packages native symbol tables in the bundle so Play can symbolicate native crashes.
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            if (project.hasProperty("ritardoStoreFile")) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.android.material:material:1.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
}

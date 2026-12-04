import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.wisam.pdftoolkit"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.wisam.pdftoolkit"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "2.0.0"

        // The OCR engine ships native libraries. Keep only the ABIs of real phones to limit the APK size.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Release signing. Values come from environment variables (CI) or from a
    // local, git-ignored `keystore.properties` file in the project root:
    //   storeFile=C:/keys/pdftoolkit.jks
    //   storePassword=...
    //   keyAlias=pdftoolkit
    //   keyPassword=...
    // Without them the release build is signed with the debug key: fine for
    // installing on your own phone, but Google Play will reject it.
    signingConfigs {
        val props = Properties()
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.exists()) propsFile.inputStream().use { props.load(it) }
        fun value(env: String, key: String): String? = System.getenv(env) ?: props.getProperty(key)

        val keystorePath = value("KEYSTORE_FILE", "storeFile")
        if (keystorePath != null && File(keystorePath).exists()) {
            create("release") {
                storeFile = File(keystorePath)
                storePassword = value("KEYSTORE_PASSWORD", "storePassword")
                keyAlias = value("KEY_ALIAS", "keyAlias")
                keyPassword = value("KEY_PASSWORD", "keyPassword")
            }
        } else {
            logger.warn("PdfToolkit: no release keystore found, the release build will be signed with the DEBUG key.")
        }
    }

    buildTypes {
        release {
            // R8: removes unused code and resources, shrinks the APK/AAB.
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    lint {
        // False positive with the K2 compiler: the producer lambdas do assign `value`
        // (through withContext), but lint does not see it.
        disable += "ProduceStateDoesNotAssignValue"
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // PDF engine (Apache PDFBox port for Android, Apache License 2.0)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // OCR engine (Tesseract, Apache License 2.0)
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
}

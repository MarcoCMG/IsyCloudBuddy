plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "fr.sos82.isycloudbuddy"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.sos82.isycloudbuddy"
        minSdk = 26
        targetSdk = 35
        versionCode = 99
        versionName = "0.3.85"
    }

    buildTypes {
        // Mise à jour testeurs (v0.3.20) : vérification GitHub +
        // téléchargement à la demande, builds debug/testeurs
        // UNIQUEMENT. En release (Play Store), le mécanisme est
        // inerte : aucune vérification, aucun téléchargement,
        // aucune installation hors Play (motif de rejet).
        debug {
            buildConfigField("boolean", "TESTER_UPDATES", "true")
        }
        // Variante DEV personnelle (v0.3.31) : installable à côté
        // de la version diffusée aux testeurs, données séparées
        // (applicationId suffixé), nom et icône distincts
        // (app/src/dev/res), AUCUNE vérification de mise à jour
        // testeurs. Build : assembleDev (ou manual_build.py
        // --variant dev). La diffusée reste assembleDebug.
        dev {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "TESTER_UPDATES", "false")
        }
        release {
            buildConfigField("boolean", "TESTER_UPDATES", "false")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    // Notifications locales + widget : rafraîchissement d'arrière-plan.
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    // Réseau + JSON (cloud Isypower en direct, sans serveur intermédiaire)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

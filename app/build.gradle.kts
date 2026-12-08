import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
}

// Clé de publication fournie par l'environnement (CI) : déchiffrée à partir de
// app/nextv-release.keystore.enc avec le secret NEXTV_KEY_PASSPHRASE, ou décodée des secrets.
val releaseKeystorePath: String? = providers.environmentVariable("NEXTV_KEYSTORE_FILE").orNull

android {
    namespace = "tv.nextv.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "tv.nextv.app"
        minSdk = 24
        targetSdk = 36
        versionCode = providers.gradleProperty("nextv.versionCode").orNull?.toIntOrNull() ?: 1
        versionName = providers.gradleProperty("nextv.versionName").orNull ?: "0.2.0"

        // Clé TMDB optionnelle fournie à la compilation (secret CI) ; l'utilisateur peut aussi la saisir.
        val tmdbKey = providers.environmentVariable("NEXTV_TMDB_API_KEY").orNull.orEmpty()
        buildConfigField("String", "TMDB_API_KEY", "\"${tmdbKey.replace("\"", "")}\"")
        // Clé football-data.org optionnelle (secret CI) pour la section Foot ; elle peut aussi se saisir dans les réglages.
        val footballKey = providers.environmentVariable("NEXTV_FOOTBALL_API_KEY").orNull.orEmpty()
        buildConfigField("String", "FOOTBALL_API_KEY", "\"${footballKey.replace("\"", "")}\"")
        // Clé AudD optionnelle (secret CI) : reconnaissance des morceaux des radios ; elle peut aussi se saisir dans les réglages.
        val auddKey = providers.environmentVariable("NEXTV_AUDD_API_KEY").orNull.orEmpty()
        buildConfigField("String", "AUDD_API_KEY", "\"${auddKey.replace("\"", "")}\"")

        // Serveurs du fournisseur King (secret CI, jamais dans le dépôt public) : principal puis secours, séparés par
        // des espaces, virgules ou retours à la ligne. Vide : pas d'onglet « King ».
        // Serveurs King ajoutés après coup (secret `NEXTV_KING_NEW_SERVERS`, sans retaper l'autre) : placés devant.
        val kingServers = listOf("NEXTV_KING_NEW_SERVERS", "NEXTV_KING_SERVERS")
            .joinToString(" ") { providers.environmentVariable(it).orNull.orEmpty() }
            .split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.distinct().joinToString(" ") { it.replace("\"", "").replace("\\", "") }
        buildConfigField("String", "KING_SERVERS", "\"$kingServers\"")
        // Serveurs du fournisseur Iron TV, de la même façon (secret CI `NEXTV_IRON_SERVERS`). Vide : pas d'onglet « Iron ».
        val ironServers = providers.environmentVariable("NEXTV_IRON_SERVERS").orNull.orEmpty()
            .split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.joinToString(" ") { it.replace("\"", "").replace("\\", "") }
        buildConfigField("String", "IRON_SERVERS", "\"$ironServers\"")
        // Serveurs du fournisseur Atlas Pro, de la même façon (secret CI `NEXTV_ATLAS_SERVERS`). Vide : pas d'onglet « Atlas ».
        val atlasServers = providers.environmentVariable("NEXTV_ATLAS_SERVERS").orNull.orEmpty()
            .split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.joinToString(" ") { it.replace("\"", "").replace("\\", "") }
        buildConfigField("String", "ATLAS_SERVERS", "\"$atlasServers\"")
        // Adresse où l'appli d'origine demande ses serveurs du moment (secrets CI `NEXTV_IRON_HOST_LOOKUP`,
        // `NEXTV_KING_HOST_LOOKUP`, jamais dans le dépôt public) : lue au lancement, la playlist suit les changements de serveur.
        fun lookup(name: String) = providers.environmentVariable(name).orNull.orEmpty().trim().replace("\"", "").replace("\\", "")
        buildConfigField("String", "IRON_HOST_LOOKUP", "\"${lookup("NEXTV_IRON_HOST_LOOKUP")}\"")
        buildConfigField("String", "KING_HOST_LOOKUP", "\"${lookup("NEXTV_KING_HOST_LOOKUP")}\"")
        buildConfigField("String", "ATLAS_HOST_LOOKUP", "\"${lookup("NEXTV_ATLAS_HOST_LOOKUP")}\"")
        // Demande signée « getappdns » de King (sel et identifiants d'API du panneau ; secrets CI, jamais dans le dépôt
        // public). Les trois ensemble : King cherche ses serveurs en direct comme l'application d'origine. Vides : King
        // garde ses serveurs intégrés (`KING_SERVERS`).
        buildConfigField("String", "KING_LOOKUP_USER", "\"${lookup("NEXTV_KING_LOOKUP_USER")}\"")
        buildConfigField("String", "KING_LOOKUP_PASS", "\"${lookup("NEXTV_KING_LOOKUP_PASS")}\"")
        buildConfigField("String", "KING_LOOKUP_SALT", "\"${lookup("NEXTV_KING_LOOKUP_SALT")}\"")
        // Demande d'enregistrement d'Atlas (POST Form `m=gu`, comme l'appli d'origine) : clé, sel et numéro de version
        // de l'appli Atlas ; secrets CI `NEXTV_ATLAS_LOOKUP_KEY`, `NEXTV_ATLAS_LOOKUP_SALT`, `NEXTV_ATLAS_LOOKUP_VERSION`
        // (jamais dans le dépôt public). Les trois avec `ATLAS_HOST_LOOKUP` : Atlas cherche ses serveurs en direct pour le
        // compte enregistré. Vides : Atlas garde ses serveurs intégrés (`ATLAS_SERVERS`).
        buildConfigField("String", "ATLAS_LOOKUP_KEY", "\"${lookup("NEXTV_ATLAS_LOOKUP_KEY")}\"")
        buildConfigField("String", "ATLAS_LOOKUP_SALT", "\"${lookup("NEXTV_ATLAS_LOOKUP_SALT")}\"")
        buildConfigField("String", "ATLAS_LOOKUP_VERSION", "\"${lookup("NEXTV_ATLAS_LOOKUP_VERSION")}\"")
        // Conversion d'un code Atlas en identifiant/mot de passe (panneau WHMCS ActivationCoder) : adresse et clés
        // dans les secrets CI `NEXTV_ATLAS_ACTIVATION`, `NEXTV_ATLAS_API_USER`, `NEXTV_ATLAS_API_PASS` (jamais dans le
        // dépôt public). Vides : l'onglet Atlas ne demande que l'identifiant et le mot de passe.
        buildConfigField("String", "ATLAS_ACTIVATION_URL", "\"${lookup("NEXTV_ATLAS_ACTIVATION")}\"")
        buildConfigField("String", "ATLAS_API_USER", "\"${lookup("NEXTV_ATLAS_API_USER")}\"")
        buildConfigField("String", "ATLAS_API_PASS", "\"${lookup("NEXTV_ATLAS_API_PASS")}\"")

        // Dépôt GitHub dont les versions publiées servent de mises à jour (lecture anonyme : dépôt public).
        val updateRepository = providers.gradleProperty("nextv.updateRepo").orNull ?: "Dayti-0/NexTV"
        buildConfigField("String", "UPDATE_REPOSITORY", "\"${updateRepository.replace("\"", "")}\"")
    }

    signingConfigs {
        // Clé de test fixe, publique (le dépôt l'est) : pour les versions de test et de debug seulement, jamais
        // pour une version publiée (signée avec la clé privée du projet, voir le workflow « Release »). Chaque version
        // s'installe par-dessus la précédente, sans désinstaller ni perdre playlists et réglages.
        getByName("debug") {
            storeFile = file("nextv-test.keystore")
            storePassword = "nextv-test"
            keyAlias = "nextv-test"
            keyPassword = "nextv-test"
        }
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = providers.environmentVariable("NEXTV_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("NEXTV_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("NEXTV_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sans clé de publication (secrets CI), l'APK est signé avec la clé de test du dépôt.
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

    testOptions {
        unitTests {
            // Robolectric rend les écrans avec les vraies ressources (captures d'écran Roborazzi).
            isIncludeAndroidResources = true
            // Captures en 1920 × 1080 : la mémoire par défaut (512 Mo) ne suffit plus.
            all {
                it.maxHeapSize = "2g"
                // Android de Robolectric (~200 Mo par version) pris sur le miroir de Maven Central chez Google :
                // Maven Central refuse souvent les machines de la CI (erreur 429, tous les essais en échec le 4/12/2026).
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            }
        }
    }

    // Un APK par processeur ARM (Fire TV, téléviseurs, box), deux fois plus léger : le moteur VLC pèse ~20 Mo par
    // processeur dans l'APK. La mise à jour intégrée télécharge celui de l'appareil ; l'APK universel (les deux
    // processeurs) reste publié pour la première installation et les versions 0.2.102 et avant.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    lint {
        // Pas de lint à la fabrication de l'APK de publication : il tourne déjà dans la CI à chaque envoi
        // (`lintDebug`). La publication y passait une à deux minutes de plus pour rien.
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // Bibliothèques natives compressées dans l'APK (moteur VLC) : téléchargement de la mise à jour deux fois plus léger.
        jniLibs {
            useLegacyPackaging = true
            // Processeurs ARM seulement, l'APK universel compris (les filtres « ndk » ne vont pas avec les APK par processeur).
            excludes += listOf("lib/x86/**", "lib/x86_64/**")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.generateKotlin", "true")
    // Schéma de chaque version des bases, gardé dans le dépôt (migrations écrites et testées à partir de lui).
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Build inclus `core/` (substitution automatique).
    implementation("tv.nextv:core:1.0")

    implementation(libs.kotlinx.coroutines.android)
    // QR code de la configuration depuis le téléphone.
    implementation(libs.zxing.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)
    // Son que l'appareil ne sait pas décoder (licence GPL v3, voir LICENSE).
    implementation(libs.media3.ffmpeg.decoder)
    // Son MPEG audio couche I et II (MP2 des enregistrements de la TNT), absent de FFmpeg et des appareils (licence LGPL).
    implementation(libs.jlayer)
    // Moteur de VLC (libVLC, licence LGPL) : lit les sons et vidéos que le lecteur de l'appli ne sait pas lire.
    implementation(libs.libvlc)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.paging.compose)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Captures d'écran : ./gradlew :app:recordRoborazziDebug
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Journal par test et durée maximale : un écran qui ne se stabilise pas est identifié au lieu de bloquer la CI.
tasks.withType<Test>().configureEach {
    testLogging {
        events("started", "passed", "skipped", "failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
    timeout.set(Duration.ofMinutes(25))
    // Tests (Robolectric) et captures répartis sur deux processus : deux fois plus vite sur 4 cœurs (CI comprise).
    // 2 Go chacun, avec les 6 Go de Gradle : tient dans les 16 Go des machines de la CI.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
}

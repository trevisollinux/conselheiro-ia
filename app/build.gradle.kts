plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.trevisolli.agendawidget"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.trevisolli.agendawidget"
        minSdk = 26
        targetSdk = 35
        // No GitHub Actions o versionCode sobe sozinho a cada build (1000 + número do build),
        // então todo APK novo instala por cima mesmo que ninguém lembre de mudar a versão.
        val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = ciBuild?.let { 1000 + it } ?: 51
        versionName = "3.8.1"
        buildConfigField("String", "BUILD_NUMBER", "\"${ciBuild ?: "local"}\"")

        // Só celulares reais (ARM): deixa o APK bem menor.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // APK de teste: chave fixa e pública (repositório aberto), para instalar por cima sem desinstalar.
    // Loja: chave de upload que só existe nos segredos do GitHub (variáveis UPLOAD_*).
    val uploadKeystore = System.getenv("UPLOAD_KEYSTORE_PATH")
    signingConfigs {
        create("fixed") {
            storeFile = file("agenda.keystore")
            storePassword = "agendawidget"
            keyAlias = "agenda"
            keyPassword = "agendawidget"
        }
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sem UPLOAD_KEYSTORE_PATH (caso do APK do GitHub Releases), assina com a chave fixa para instalar por cima.
            signingConfig = if (uploadKeystore != null) signingConfigs.getByName("upload") else signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources.excludes += listOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/LICENSE.txt", "META-INF/NOTICE.txt")
        resources.merges += listOf("META-INF/mailcap", "META-INF/javamail.providers")
    }
    testOptions {
        // Testes de JVM: chamadas ao Android devolvem valores padrão em vez de quebrar.
        unitTests.isReturnDefaultValues = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    implementation("androidx.datastore:datastore-preferences-core:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // IMAP (e-mail) no Android
    implementation("com.sun.mail:android-mail:1.6.7")
    implementation("com.sun.mail:android-activation:1.6.7")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

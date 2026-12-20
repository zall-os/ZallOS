import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// credenciais de desenvolvedor do ScreenScraper (pedir em screenscraper.fr) — ficam fora do git, em local.properties
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun lp(k: String) = "\"" + localProps.getProperty(k, "") + "\""

android {
    namespace = "dev.zall.os"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.zall.os"
        minSdk = 29          // Android 10+ (o RG DS vem com Android 14)
        targetSdk = 34
        versionCode = 66
        versionName = "0.17.1"
        buildConfigField("String", "SS_DEVID", lp("ss.devid"))
        buildConfigField("String", "SS_DEVPASSWORD", lp("ss.devpassword"))
        // repositório do GitHub onde saem as versões novas (aviso de atualização dentro do app)
        buildConfigField("String", "UPDATE_REPO", "\"" + localProps.getProperty("update.repo", "") + "\"")
    }
    buildFeatures { buildConfig = true }

    // chave de assinatura: fica fora do git (caminho em local.properties → signing.store).
    // Toda versão precisa da mesma chave, senão a atualização dentro do app não instala por cima.
    signingConfigs {
        create("zallos") {
            val f = localProps.getProperty("signing.store")?.let { file(it) }
            if (f != null && f.exists()) {
                storeFile = f
                storePassword = localProps.getProperty("signing.password", "android")
                keyAlias = localProps.getProperty("signing.alias", "androiddebugkey")
                keyPassword = localProps.getProperty("signing.password", "android")
            } else initWith(getByName("debug"))
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("zallos")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// Sem AndroidX nem bibliotecas de UI: só o Android e a biblioteca padrão do Kotlin, para o APK ficar pequeno.
dependencies {
    implementation("com.google.android.gms:play-services-auth:21.3.0")
}

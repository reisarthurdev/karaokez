// Plugin do YouTube: NewPipeExtractor + implementação do contrato :youtube-api.
// Sai como um APK sem telas, que o app carrega com DexClassLoader. Assim dá pra trocar a
// versão do NewPipe sem reinstalar o app (botão "Atualizar ferramentas").
plugins {
    alias(libs.plugins.android.application)
}

// O CI passa -PnewpipeVersion=<última tag>; localmente usa a do catálogo.
val newpipeVersion: String = providers.gradleProperty("newpipeVersion").getOrElse(libs.versions.newpipe.get())

android {
    namespace = "com.reisarthurdev.karaokez.ytplugin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.reisarthurdev.karaokez.ytplugin"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = newpipeVersion
        buildConfigField("String", "EXTRACTOR_VERSION", "\"$newpipeVersion\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        // Mesma versão de desugaring do app: as classes j$ vêm do app (classloader pai).
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug") // assinatura não é verificada no carregamento
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    compileOnly(project(":youtube-api")) // fornecido pelo app em tempo de execução
    implementation("com.github.TeamNewPipe:NewPipeExtractor:$newpipeVersion")
}

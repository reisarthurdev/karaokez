plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Assinatura: se houver secrets do GitHub Actions, usa a chave deles; senão, a chave de debug
// FIXA do repositório (app/debug.keystore, senha pública "android"). Chave fixa = toda
// atualização instala por cima da anterior, sem precisar configurar nada.
val keystorePath: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "com.reisarthurdev.karaokez"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.reisarthurdev.karaokez"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"

        ndk {
            // ONNX Runtime traz libs nativas grandes; arm64 cobre praticamente todo celular atual.
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8: remove código e recursos não usados das bibliotecas e otimiza o resto.
            // (O NewPipe, que não convivia com o R8, mora no plugin e não passa por aqui.)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        // Desugaring mantido por compatibilidade com APIs Java novas em Android antigo.
        isCoreLibraryDesugaringEnabled = true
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

    androidResources {
        // O plugin (.apk) já vem comprimido por dentro; o modelo .onnx fica comprimido (~1 MB a menos)
        // porque só é copiado dos assets uma vez.
        noCompress += "apk"
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
                "META-INF/*.kotlin_module",
            )
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.palette)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.onnxruntime.android)
    implementation(project(":youtube-api"))
}

// ---------------------------------------------------------------------------------------------
// Plugin do YouTube embutido nos assets: o app funciona offline desde a primeira abertura e o
// botão "Atualizar ferramentas" só troca por uma versão mais nova (ver ToolsManager).
// ---------------------------------------------------------------------------------------------
val newpipeVersion: String = providers.gradleProperty("newpipeVersion").getOrElse(libs.versions.newpipe.get())
val toolsAssetsDir = layout.buildDirectory.dir("generated/toolsAssets")

val bundleYoutubePlugin by tasks.registering(Copy::class) {
    dependsOn(":youtube-plugin:assembleRelease")
    from(project(":youtube-plugin").layout.buildDirectory.file("outputs/apk/release/youtube-plugin-release.apk"))
    rename { "youtube-plugin.apk" }
    into(toolsAssetsDir.map { it.dir("tools") })
    val version = newpipeVersion
    val versionFile = toolsAssetsDir.map { it.file("tools/youtube-plugin.version") }
    inputs.property("newpipeVersion", version)
    doLast { versionFile.get().asFile.writeText(version) }
}

android.sourceSets.getByName("main").assets.srcDir(toolsAssetsDir)
tasks.named("preBuild") { dependsOn(bundleYoutubePlugin) }

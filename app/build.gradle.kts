plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Assinatura de release vem de variáveis de ambiente (secrets do GitHub Actions).
// Sem elas, o release é assinado com a chave de debug, só pra não sair um APK inválido.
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
            // Sem R8: NewPipeExtractor (Rhino) e ONNX Runtime usam reflexão/JNI e
            // minificar sem poder testar no aparelho é pedir crash em produção.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        // NewPipeExtractor exige desugaring com java.nio abaixo do API 33.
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
        noCompress += listOf("apk", "onnx") // copiados dos assets por stream; sem compressão é mais rápido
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
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.palette)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)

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

// AGP 9 compila Kotlin sozinho: não é preciso aplicar o plugin kotlin-android.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // KSP gera em tempo de compilação o código do Room a partir das anotações (@Entity, @Dao).
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.softwaremchaves.entraesai"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.softwaremchaves.entraesai"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Servidor de sync padrão (igual em debug e release); o app não conhece outro endereço sem convite ou código.
        buildConfigField("String", "SYNC_SERVER_URL", "\"https://entraesai-sync.sellernotification.workers.dev\"")
    }

    buildTypes {
        // Instalação de testes, ao lado do app de verdade: outro id, nome "Entra&Sai DEBUG" e ícone de obra
        // (src/debug). Os testes de aparelho rodam aqui e podem apagar estes dados à vontade.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // O app de verdade (uso pessoal, sem loja): mesmo id de antes e assinado com a chave debug desta máquina,
        // para `installRelease` atualizar o app já instalado sem desinstalar (e sem perder os dados).
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(21)
}

// Os esquemas exportados viram assets dos testes de aparelho (teste de migração).
android.sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

ksp {
    // Esquema do banco versionado no git: base para escrever migrações depois.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":domain"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)
    // Leitor de QR do Google (sem permissão de câmera) e gerador de QR do convite.
    implementation(libs.play.code.scanner)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.kotlin.test.junit)
    // SQLite de verdade na JVM: o teste da migração 3 -> 4 roda o SQL real sem precisar de aparelho.
    testImplementation(libs.sqlite.jdbc)
    androidTestImplementation(libs.kotlin.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
}

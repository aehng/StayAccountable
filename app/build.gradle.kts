import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.example.stayaccountable"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.stayaccountable"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The model library is large, so leave out 32-bit x86.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }

        // -PfirebaseEmulator=true points the app at local emulators (reach them with `adb reverse`).
        buildConfigField("boolean", "USE_EMULATOR", (providers.gradleProperty("firebaseEmulator").orNull == "true").toString())
    }

    buildFeatures { buildConfig = true }

    // The word list is shared with the other clients.
    sourceSets["main"].assets.srcDir(rootProject.file("spec/wordlists"))

    // Google's text embedder model (Apache 2.0), fetched at build time and checked.
    sourceSets["main"].assets.srcDir("build/models")
    sourceSets["debug"].assets.srcDir(rootProject.file("spec/eval"))

    buildTypes {
        release {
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
    kotlin {
        jvmToolchain(17)
    }
}

val fetchModel by tasks.registering {
    val url = "https://storage.googleapis.com/mediapipe-models/text_embedder/universal_sentence_encoder/float32/latest/universal_sentence_encoder.tflite"
    val sha256 = "89ad3c74175dd8caa398cc22b657296d94302d20c525c12b58b29420f7249749"
    val target = layout.buildDirectory.file("models/universal_sentence_encoder.tflite")
    inputs.property("sha256", sha256)
    outputs.file(target)
    doLast {
        val file = target.get().asFile
        uri(url).toURL().openStream().use { input -> file.outputStream().use(input::copyTo) }
        val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        if (actual != sha256) {
            file.delete()
            throw GradleException("The downloaded model does not match its checksum: $actual")
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchModel) }

dependencies {
    implementation("com.google.mediapipe:tasks-text:0.10.35")
    // On-phone text recognition, for browsers that do not share their page.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    implementation(platform("com.google.firebase:firebase-bom:32.7.2"))
    implementation("com.google.firebase:firebase-auth-ktx")
    // Sign in with Google.
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.google.firebase:firebase-firestore-ktx")
    implementation("com.google.firebase:firebase-messaging-ktx")
    implementation(project(":engine"))
    implementation(libs.androidx.work.runtime.ktx)
}
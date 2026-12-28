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

    sourceSets["main"].assets.srcDir("build/context-model")

    // Stored as it is, so the model can be read straight from the installed app.
    androidResources { noCompress += "onnx" }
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

// The context classifier: eliasalbouzidi/distilbert-nsfw-text-classifier (Apache 2.0), as the compressed
// ONNX copy published by jdp8. Fetched at build time at a fixed revision and checked.
val fetchModel by tasks.registering {
    val base = "https://huggingface.co/jdp8/distilbert-nsfw-text-classifier/resolve/c8578cfc1f8a99098682c715aa1194b7ae506aae"
    val files = mapOf(
        "onnx/model_int8.onnx" to ("context.onnx" to "1ab89445dea26129bac038cd6e8c65f220ef2150cc56ede854c807cadfbb3bc7"),
        "vocab.txt" to ("context-vocab.txt" to "07eced375cec144d27c900241f3e339478dec958f92fddbc551f295c992038a3"),
    )
    val folder = layout.buildDirectory.dir("context-model")
    inputs.property("files", files.values.map { it.second })
    outputs.dir(folder)
    doLast {
        for ((remote, local) in files) {
            val file = folder.get().file(local.first).asFile
            uri("$base/$remote").toURL().openStream().use { input -> file.outputStream().use(input::copyTo) }
            val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            if (actual != local.second) {
                file.delete()
                throw GradleException("$remote does not match its checksum: $actual")
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchModel) }

dependencies {
    // Runs the context classifier on the phone.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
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
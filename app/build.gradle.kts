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
        // Also check each picture on the screen by itself. Off unless asked for, while its cost is weighed.
        buildConfigField("boolean", "EACH_PICTURE", (providers.gradleProperty("eachPicture").orNull == "true").toString())
        // Lets a partner say a flag was right or wrong. Off unless asked for; the web has its own switch.
        buildConfigField("boolean", "FLAG_FEEDBACK", (providers.gradleProperty("flagFeedback").orNull == "true").toString())
    }

    buildFeatures { buildConfig = true }

    // The word list is shared with the other clients.
    sourceSets["main"].assets.srcDir(rootProject.file("spec/wordlists"))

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
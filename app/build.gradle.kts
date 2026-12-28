import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.dovecoteescapee.byedpi"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.byedpifork.russia"
        minSdk = 26
        targetSdk = 35
        versionCode = 50
        val randomBuild4 = (1000..9999).random()
        versionName = "1.7.5-beta1"

        // Приватные ключи чата из chat_secrets.properties (в .gitignore, на GitHub не попадают)
        val chatSecretsFile = rootProject.file("chat_secrets.properties")
        val chatProps = Properties()
        if (chatSecretsFile.exists()) {
            chatSecretsFile.inputStream().use { chatProps.load(it) }
        }
        val chatDbUrl = chatProps.getProperty("CHAT_FIREBASE_DB_URL", "").trim().trimEnd('/')
        val chatApiKey = chatProps.getProperty("CHAT_FIREBASE_API_KEY", "").trim()
        buildConfigField("String", "CHAT_DB_URL", "\"$chatDbUrl\"")
        buildConfigField("String", "CHAT_API_KEY", "\"$chatApiKey\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
        }
        create("release") {
            initWith(getByName("debug"))
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    flavorDimensions += "core"
    productFlavors {
        create("xray") {
            dimension = "core"
            applicationIdSuffix = ""
            versionNameSuffix = "-Xray"
        }
        create("singbox") {
            dimension = "core"
            applicationIdSuffix = ""
            versionNameSuffix = "-SingBox"
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("src/main/jniLibs")
        }
        getByName("singbox") {
            jniLibs.srcDirs("src/singbox/jniLibs")
            assets.srcDirs("src/singbox/assets")
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(files("libs/libv2ray.aar"))
    implementation("androidx.fragment:fragment-ktx:1.8.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.takisoft.preferencex:preferencex:1.1.0")
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")
    implementation("androidx.transition:transition-ktx:1.5.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("net.java.dev.jna:jna:5.14.0@aar")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
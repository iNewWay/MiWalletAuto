plugins {
    id("com.android.application")
}

android {
    namespace = "com.newv.miwalletauto"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.newv.miwalletauto"
        minSdk = 26
        targetSdk = 36
        versionCode = 102
        versionName = "1.0.2"
    }

    signingConfigs {
        // 发行包用本机 debug 证书签名，方便直接安装（自用模块，不上架商店）
        create("release") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf("META-INF/*.kotlin_module", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    compileOnly(files("libs/xposed-api-stub.jar"))
}



plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val prepareNative by tasks.registering(Exec::class) {
    workingDir(rootDir)
    commandLine("python3", "prepare_native.py")
    inputs.file(rootProject.file("prepare_native.py"))
    outputs.dir(rootProject.file(".native/transcribe-cpp-sys-0.5.2"))
    outputs.dir(layout.buildDirectory.dir("generated/nativeNotices"))
}

android {
    namespace = "dev.mynah.app"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "dev.mynah.app"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += providers.gradleProperty("mynahAbi").getOrElse("arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_static",
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DTRANSCRIBE_SOURCE_DIR=${rootDir}/.native/transcribe-cpp-sys-0.5.2",
                )
                targets += "mynah"
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/nativeNotices"))
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release { isMinifyEnabled = false }
    }
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name == "preBuild") {
        dependsOn(prepareNative)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

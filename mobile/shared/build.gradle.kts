plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    android {
        namespace = "com.imgsim.shared"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 29
        withHostTest {}
    }

    iosArm64 {
        binaries.framework {
            baseName = "Shared"
            isStatic = false  // dynamic: Gradle links Compose's native deps, Xcode just embeds it
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            implementation(libs.coroutines.core)
            implementation(libs.okio)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.coroutines.android)
            implementation(libs.onnxruntime.android)
            implementation(libs.work.runtime)
            implementation(libs.activity.compose)
        }
    }
}

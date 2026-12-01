plugins {
    id("org.jetbrains.kotlin.multiplatform")
    alias(libs.plugins.android.kotlin.multiplatform.library)
    id("com.android.lint")
}

kotlin {
    jvmToolchain(21)

    android {
        namespace = "hu.reelee81.reepdf.rules"
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 26
    }

    jvm()

    sourceSets {
        jvmTest.dependencies {
            implementation(libs.junit)
        }
    }
}

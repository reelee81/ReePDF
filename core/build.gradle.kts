plugins {
    id("org.jetbrains.kotlin.jvm")
    id("com.android.lint")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":rules"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

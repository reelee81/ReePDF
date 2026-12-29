plugins {
    alias(libs.plugins.android.library)
}

kotlin {
    jvmToolchain(21)
}

android {
    namespace = "hu.reelee81.reepdf.pdf"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        isCoreLibraryDesugaringEnabled = true
    }
}

val mupdfLinux = configurations.create("mupdfLinux")

dependencies {
    implementation(project(":core"))
    api(libs.itextpdf.kernel)
    api(libs.itextpdf.bc.adapter)
    api(libs.itextpdf.bc.connector)
    api(libs.mupdf.fitz) {
        artifact {
            type = "aar"
            extension = "aar"
        }
    }
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    testImplementation(libs.junit)
    mupdfLinux(libs.mupdf.linux) {
        artifact {
            type = "so"
            extension = "so"
        }
    }
}

val mupdfLinuxLibrary = tasks.register<Sync>("mupdfLinuxLibrary") {
    description = "Copies the MuPDF library for Linux to the folder the unit tests load it from."
    from(mupdfLinux)
    into(layout.buildDirectory.dir("mupdf-linux"))
    rename { "libmupdf_java.so" }
}

tasks.withType<Test>().configureEach {
    enabled = System.getProperty("os.name") == "Linux" && System.getProperty("os.arch") == "amd64"
    if (enabled) {
        inputs.files(mupdfLinuxLibrary).withPropertyName("mupdfLinuxLibrary").withPathSensitivity(PathSensitivity.NONE)
        systemProperty("java.library.path", layout.buildDirectory.dir("mupdf-linux").get().asFile.path)
    }
}

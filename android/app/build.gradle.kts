plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.spyral.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.spyral.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-beta"
        // Spotify's sign-in piece answers on spyral://callback.
        manifestPlaceholders["redirectSchemeName"] = "spyral"
        manifestPlaceholders["redirectHostName"] = "callback"
    }

    // The release key lives outside the repository: its path and password come from the user's own
    // ~/.gradle/gradle.properties. Without them a release build comes out unsigned.
    val storeFile = providers.gradleProperty("spyralStoreFile").orNull
    val storePassword = providers.gradleProperty("spyralStorePassword").orNull
    signingConfigs {
        if (storeFile != null && storePassword != null) {
            create("spyral") {
                this.storeFile = file(storeFile)
                this.storePassword = storePassword
                keyAlias = providers.gradleProperty("spyralKeyAlias").orNull ?: "spyral"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("spyral")?.let { signingConfig = it }
            // Off: R8's package-scoped optimization made Kotlin's own classes inaccessible and the signed
            // copy crashed at start (IllegalAccessError, seen on the phone 2026-12-21). Size is not a concern here.
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

/** Copies the repository's stations.json (the 11 official stations) into the app, so there is one list for PC and phone. */
abstract class CopyStations : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.mkdirs()
        source.get().asFile.copyTo(File(out, "stations.json"), overwrite = true)
    }
}

val copyStations = tasks.register<CopyStations>("copyStations") {
    source.set(rootProject.layout.projectDirectory.file("../stations.json"))
}

/** Copies the user agreement the PC installer shows, so Spyral on Android shows the very same text. */
abstract class CopyTerms : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.mkdirs()
        source.get().asFile.copyTo(File(out, "terms.txt"), overwrite = true)
    }
}

val copyTerms = tasks.register<CopyTerms>("copyTerms") {
    source.set(rootProject.layout.projectDirectory.file("../src-tauri/terms.txt"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyStations, CopyStations::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(copyTerms, CopyTerms::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.gson)
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation(files("libs/spotify-auth-release-2.1.0.aar"))
    testImplementation(libs.junit)
}

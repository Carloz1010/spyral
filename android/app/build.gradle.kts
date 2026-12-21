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

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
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

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyStations, CopyStations::outputDir)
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

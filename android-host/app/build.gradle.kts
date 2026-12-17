plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val generatedHostAssets = layout.buildDirectory.dir("generated/hostAssets")

// Use the exact repository checkout selected by GitHub Actions / Android Studio.
// Do not download main.zip here: that can package a different commit from the build.
val prepareHostAssets by tasks.registering {
    val repositoryRoot = rootProject.projectDir.parentFile
    inputs.files(fileTree(repositoryRoot) {
        exclude(".git/**", ".github/**", "android-host/**")
    })
    outputs.dir(generatedHostAssets)

    doLast {
        val sourceRoot = repositoryRoot
        require(sourceRoot.resolve("serve_1404.py").isFile) {
            "Repository checkout does not contain serve_1404.py"
        }
        require(sourceRoot.resolve("index.html").isFile) {
            "Repository checkout does not contain index.html"
        }

        val destination = generatedHostAssets.get().file("repo").asFile
        destination.deleteRecursively()
        destination.mkdirs()

        copy {
            from(sourceRoot)
            into(destination)
            exclude(".git/**", ".github/**", "android-host/**")
        }

        val manifest = destination.resolve("host_file_manifest.txt")
        val relativeFiles = destination.walkTopDown()
            .filter { it.isFile && it != manifest }
            .map { it.relativeTo(destination).invariantSeparatorsPath }
            .sorted()
            .toList()

        require(relativeFiles.contains("serve_1404.py")) {
            "Asset manifest is missing serve_1404.py"
        }
        require(relativeFiles.contains("index.html")) {
            "Asset manifest is missing index.html"
        }
        manifest.writeText(relativeFiles.joinToString("\n") + "\n", Charsets.UTF_8)
        check(manifest.isFile && manifest.length() > 0) {
            "Failed to generate host_file_manifest.txt"
        }
    }
}

android {
    namespace = "cl.tittor.ps4host1404"
    compileSdk = 36

    defaultConfig {
        applicationId = "cl.tittor.ps4host1404"
        minSdk = 24
        targetSdk = 32
        versionCode = 1
        versionName = "1.0.0"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    sourceSets.getByName("main").assets.srcDir(generatedHostAssets)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

chaquopy {
    defaultConfig {
        version = "3.11"
    }
}

tasks.named("preBuild").configure {
    dependsOn(prepareHostAssets)
}

import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val generatedHostAssets = layout.buildDirectory.dir("generated/hostAssets")

val downloadHostAssets by tasks.registering {
    outputs.dir(generatedHostAssets)
    doLast {
        val workDir = layout.buildDirectory.dir("hostSource").get().asFile
        workDir.deleteRecursively()
        workDir.mkdirs()

        val archive = workDir.resolve("1404hen-main.zip")
        URL("https://github.com/elsrcool-png/1404hen/archive/refs/heads/main.zip").openStream().use { input ->
            archive.outputStream().use { output -> input.copyTo(output) }
        }

        copy {
            from(zipTree(archive))
            into(workDir.resolve("unpacked"))
        }

        val sourceRoot = workDir.resolve("unpacked/1404hen-main")
        require(sourceRoot.resolve("serve_1404.py").isFile) {
            "The downloaded repository does not contain serve_1404.py"
        }
        val destination = generatedHostAssets.get().file("repo").asFile
        destination.deleteRecursively()
        copy {
            from(sourceRoot)
            into(destination)
            exclude(".git/**")
        }

        val manifest = destination.resolve("host_file_manifest.txt")
        val relativeFiles = destination.walkTopDown()
            .filter { it.isFile && it != manifest }
            .map { it.relativeTo(destination).invariantSeparatorsPath }
            .sorted()
            .toList()
        require(relativeFiles.contains("serve_1404.py")) { "Asset manifest is missing serve_1404.py" }
        require(relativeFiles.contains("index.html")) { "Asset manifest is missing index.html" }
        manifest.writeText(relativeFiles.joinToString("\n") + "\n", Charsets.UTF_8)
        check(manifest.isFile && manifest.length() > 0) { "Failed to generate host_file_manifest.txt" }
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
    dependsOn(downloadHostAssets)
}

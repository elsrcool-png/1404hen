plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val generatedHostAssets = layout.buildDirectory.dir("generated/hostAssets")

// Package the complete checked-out jailbreak repository into the APK.
// No manifest and no network download at runtime or during asset staging.
val prepareHostAssets by tasks.registering {
    val repositoryRoot = rootProject.projectDir.parentFile
    inputs.files(fileTree(repositoryRoot) {
        exclude(".git/**", ".github/**", "android-host/**")
    })
    outputs.dir(generatedHostAssets)

    doLast {
        require(repositoryRoot.resolve("serve_1404.py").isFile) {
            "Repository checkout does not contain serve_1404.py"
        }
        require(repositoryRoot.resolve("index.html").isFile) {
            "Repository checkout does not contain index.html"
        }
        require(repositoryRoot.resolve("chain_afunix.js").isFile) {
            "Repository checkout does not contain chain_afunix.js"
        }
        require(repositoryRoot.resolve("hen.bin").isFile) {
            "Repository checkout does not contain hen.bin"
        }

        val destination = generatedHostAssets.get().file("repo").asFile
        destination.deleteRecursively()
        destination.mkdirs()
        copy {
            from(repositoryRoot)
            into(destination)
            exclude(".git/**", ".github/**", "android-host/**")
        }

        listOf("serve_1404.py", "index.html", "chain_afunix.js", "hen.bin").forEach {
            check(destination.resolve(it).isFile) {
                "Required host asset was not packaged: $it"
            }
        }
        val packagedFiles = destination.walkTopDown().count { it.isFile }
        check(packagedFiles >= 15) {
            "Host repository copy looks incomplete: only $packagedFiles files"
        }
    }
}

android {
    namespace = "cl.tittor.ps4host1404"
    compileSdk = 36

    defaultConfig {
        applicationId = "cl.tittor.ps4host1404.pkgmanager"
        minSdk = 24
        targetSdk = 35
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
        versionCode = 7
        versionName = "1.3.1"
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

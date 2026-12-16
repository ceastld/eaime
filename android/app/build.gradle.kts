plugins { id("com.android.application") }
android {
    namespace = "cc.alinko.eaime"
    compileSdk = 37
    defaultConfig {
        applicationId = "cc.alinko.eaime"
        minSdk = 29
        targetSdk = 37
        versionCode = 7
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resValue("string", "app_name", "Ea 输入法")
    }
    buildFeatures { resValues = true }
    buildTypes {
        debug {
            applicationIdSuffix = ".lab"
            versionNameSuffix = "-lab"
            resValue("string", "app_name", "Ea 输入法 · 实验版")
        }
    }
    sourceSets["main"].jniLibs.directories.add("build/rust")
    sourceSets["main"].assets.directories.add("../../fixtures")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core:1.19.0")
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("com.google.code.gson:gson:2.14.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

tasks.withType<Test>().configureEach {
    systemProperty("java.library.path", rootProject.file("../target/release").absolutePath)
    // Integration is optional for builds outside the companion workspace.
    System.getenv("ALINKO_FAVORITES_DIR")?.let { inputs.property("favoritesService", it); outputs.upToDateWhen { false } }
}

tasks.named("preBuild") {
    doFirst {
        for (abi in listOf("arm64-v8a", "x86_64")) {
            check(file("build/rust/$abi/libeaime_android.so").isFile) {
                "Missing Rust library for $abi. Run pwsh ./android/build.ps1 from the repository root."
            }
        }
    }
}

plugins { id("com.android.application") }
android {
    namespace = "cc.alinko.eaime.probe"
    compileSdk = 36
    defaultConfig {
        applicationId = "cc.alinko.eaime.probe"
        minSdk = 29
        targetSdk = 35
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

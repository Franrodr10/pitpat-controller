plugins { alias(libs.plugins.android.application) }

android {
    namespace = "io.github.franrodr10.prueba"
    compileSdk = 37
    defaultConfig { minSdk = 29; targetSdk = 32; versionCode = 1; versionName = "1" }
    flavorDimensions += "papel"
    productFlavors {
        create("banco") { applicationId = "com.bancsabadell.prueba" }
        create("wallet") { applicationId = "com.google.android.apps.walletnfcrel" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

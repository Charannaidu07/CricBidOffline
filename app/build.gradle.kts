plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "in.cricbid.offline"
    compileSdk = 35
    defaultConfig { applicationId = "in.cricbid.offline"; minSdk = 26; targetSdk = 35; versionCode = 10; versionName = "10.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

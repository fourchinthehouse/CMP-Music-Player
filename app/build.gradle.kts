import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val cmpSigning=Properties().apply {
    val settings=rootProject.file("private-signing/signing.properties")
    if(settings.exists()) settings.inputStream().use { load(it) }
}
android {
    namespace = "app.luma.player"
    compileSdk = 35
    defaultConfig { applicationId = "app.luma.player"; minSdk = 21; targetSdk = 35; versionCode = 48; versionName = "1.9.6" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = false }
    signingConfigs {
        if(cmpSigning.isNotEmpty()) create("production") {
            storeFile=rootProject.file(cmpSigning.getProperty("storeFile"))
            storePassword=cmpSigning.getProperty("storePassword")
            keyAlias=cmpSigning.getProperty("keyAlias")
            keyPassword=cmpSigning.getProperty("keyPassword")
        }
    }
    buildTypes {
        getByName("release") {
            isDebuggable=false; isMinifyEnabled=true; isShrinkResources=false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if(cmpSigning.isNotEmpty()) signingConfig=signingConfigs.getByName("production")
        }
        create("releaseProbe") {
            initWith(getByName("release")); applicationIdSuffix=".releaseprobe"
            matchingFallbacks+=listOf("release")
        }
        create("preview") {
            initWith(getByName("release"))
            signingConfig=signingConfigs.getByName("debug")
            matchingFallbacks+=listOf("release")
        }
    }
}
tasks.register<JavaExec>("checkAudioDsp") {
    dependsOn("compileDebugUnitTestKotlin")
    classpath = files(layout.buildDirectory.dir("tmp/kotlin-classes/debugUnitTest"),layout.buildDirectory.dir("tmp/kotlin-classes/debug")) + configurations.getByName("debugUnitTestRuntimeClasspath")
    mainClass.set("app.luma.player.LyricsTest")
}

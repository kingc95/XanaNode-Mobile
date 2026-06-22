plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val generateStackAssets by tasks.registering(Exec::class) {
    val outputDir = layout.buildDirectory.dir("generated/xananode-assets")
    inputs.dir(file("../../XanaNode-Protocol"))
    inputs.dir(file("../../XanaNode-Core-SDK"))
    inputs.dir(file("../../XanaNode-Workspace"))
    inputs.dir(file("src/main"))
    outputs.dir(outputDir)
    workingDir = file("../")
    commandLine(
        "node",
        "tools/export-mobile-stack-assets.mjs",
        outputDir.get().asFile.absolutePath
    )
}

android {
    namespace = "com.xananode.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xananode.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/xananode-assets"))
}

tasks.named("preBuild") {
    dependsOn(generateStackAssets)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

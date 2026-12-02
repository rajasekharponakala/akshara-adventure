plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "io.github.rajasekharponakala.akshara"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.rajasekharponakala.akshara"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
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

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric screenshot tests need merged resources (theme, strings).
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.maxHeapSize = "2g"
        }
    }
}

// Robolectric normally downloads its Android runtime jar itself at test time, bypassing
// Gradle's caching and retries. Resolve it through Gradle and run Robolectric offline.
// One configuration per SDK: both jars share Maven coordinates, so a single configuration
// would let Gradle's version-conflict resolution silently keep only the newest one.
val robolectricRuntime34: Configuration by configurations.creating
val robolectricRuntime35: Configuration by configurations.creating
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-jars")
val prepareRobolectricRuntime by tasks.registering(Copy::class) {
    from(robolectricRuntime34, robolectricRuntime35)
    into(robolectricJarsDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
}

roborazzi {
    // Reference screenshots live in the repo so changes show up in review.
    outputDir.set(file("src/test/screenshots"))
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    testImplementation(composeBom)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.32.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // Robolectric 4.14.1 runtimes: SDK 34 runs ScreenshotTest (@Config), and SDK 35
    // (compileSdk) is used to load the app's resources.
    robolectricRuntime34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    robolectricRuntime35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

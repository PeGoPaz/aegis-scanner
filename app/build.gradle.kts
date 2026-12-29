plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.kover)
    alias(libs.plugins.detekt)
}

// Where the signing key is. Only the release workflow sets it; without it the release APK is left unsigned.
val keystorePath = System.getenv("AEGIS_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }

android {
    namespace = "tech.vladr.aegis"
    // The newest Android APIs to compile against; the AndroidX libraries ask for 37.
    compileSdk = 37

    defaultConfig {
        applicationId = "tech.vladr.aegis"
        // Android 12: the first version with the Bluetooth permissions Aegis will need in v2.
        minSdk = 31
        targetSdk = 37
        versionCode = 3
        versionName = "0.3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("AEGIS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("AEGIS_KEY_ALIAS")
                keyPassword = System.getenv("AEGIS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // The screenshot tests draw the real screens on the JVM, with the app's resources.
        unitTests.isIncludeAndroidResources = true
    }

    buildFeatures {
        compose = true
        // BuildConfig.VERSION_NAME, shown on the Settings screen.
        buildConfig = true
    }
}

room {
    // The database schema of each version, kept in the repository, so that a
    // change to the tables shows up in review and migrations can be checked.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    // Room's migration tests read the schemas with kotlinx.serialization 1.8, and the test
    // APK must use the app's versions; Navigation alone would hold the app at 1.7.3, and
    // the mix fails at run time (AbstractMethodError in MigrationTest).
    implementation(platform(libs.kotlinx.serialization.bom))
    implementation(libs.maplibre)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

kover {
    reports {
        filters {
            excludes {
                // Code that Room, Compose and the build generate: nobody writes it, so its coverage says nothing.
                classes("*_Impl", "*_Impl\$*", "*.BuildConfig", "*ComposableSingletons*")
            }
        }
        verify {
            rule {
                // The JVM tests must keep covering at least this share of lines, in percent: 72 when
                // this was set, with room for a change that adds a little untested UI. CI runs koverVerify.
                minBound(65)
            }
        }
    }
}

detekt {
    // Kotlin static analysis; CI runs ./gradlew :app:detekt. The rules are detekt's defaults with
    // the few changes Compose needs in config/detekt/detekt.yml.
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    source.setFrom("src/main/java", "src/test/java", "src/androidTest/java")
    // The findings the code already had when detekt was added: they are let through, anything new
    // fails. ./gradlew :app:detektBaseline writes the file again after they are fixed.
    baseline = file("detekt-baseline.xml")
    basePath.set(rootDir)
}

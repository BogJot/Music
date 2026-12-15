import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Номер сборки на GitHub — чтобы каждая новая версия ставилась поверх старой.
val buildNumber = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull() ?: 1

android {
    namespace = "dev.bogjot.music"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.bogjot.music"
        minSdk = 33
        targetSdk = 36
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"

        // Только 64-битные телефоны (все современные): нейросеть для остальных процессоров весит ещё 110 МБ.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Один постоянный ключ подписи: тогда обновления ставятся поверх без удаления приложения.
    // Ключ лежит в репозитории — для личного приложения это нормально.
    signingConfigs {
        create("personal") {
            storeFile = rootProject.file("keystore/personal.jks")
            storePassword = "android"
            keyAlias = "music"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("personal")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("personal")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        // Библиотеки в APK сжаты (иначе нейросеть занимает в нём 36 МБ вместо ~14).
        jniLibs { useLegacyPackaging = true }
        resources {
            // Лишние файлы из библиотек NewPipeExtractor (jsoup и др.), мешают сборке.
            excludes += setOf(
                "META-INF/README.md",
                "META-INF/CHANGES",
                "META-INF/COPYRIGHT",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
            )
        }
    }

    testOptions {
        // Снимки экранов (Robolectric + Roborazzi) берут ресурсы приложения: шрифты, иконки.
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        // Проверки стиля не должны останавливать сборку личного приложения.
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.withType<Test>().configureEach {
    // Снимки экранов «Итогов года»: ./gradlew :app:testDebugUnitTest -Pscreenshots=true (картинки в build/screenshots).
    val shots = providers.gradleProperty("screenshots").getOrElse("false")
    systemProperty("screenshots", shots)
    systemProperty("screenshots.dir", layout.buildDirectory.dir("screenshots").get().asFile.path)
    systemProperty("roborazzi.test.record", shots)
}

dependencies {
    implementation(project(":playback"))
    implementation(project(":core:data"))
    implementation(project(":sources:newpipe"))
    implementation(project(":sources:spotify-link"))
    implementation(project(":sources:ytm-account"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)

    implementation(libs.coil.compose)
    implementation(libs.reorderable)
    implementation(libs.coil.network.okhttp)
    implementation(libs.guava)
    // Сохранение песни как видео (обложка, название, полоски громкости).
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.okhttp)
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.coil.test)
    debugImplementation(platform(libs.androidx.compose.bom))
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

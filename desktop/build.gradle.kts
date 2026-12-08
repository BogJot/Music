import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Версия для ПК (Windows). Поиск, источники звука, тексты и подбор пар — те же модули,
// что у телефона (:sources:*, :core:domain). Свои здесь только интерфейс, библиотека
// (файл JSON) и плеер: звук разбирает ffmpeg, играет Java Sound.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":sources:newpipe"))
    implementation(project(":sources:spotify-link"))
    implementation(project(":sources:ytm-account"))

    implementation(compose.desktop.currentOs)
    implementation(libs.compose.desktop.material3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}

tasks.test {
    // Живая проверка звука (YouTube → прокси → ffmpeg, запасной SoundCloud): -Plive=true -Pffmpeg=путь.
    systemProperty("live", providers.gradleProperty("live").getOrElse("false"))
    systemProperty("ffmpeg", providers.gradleProperty("ffmpeg").getOrElse("ffmpeg"))
    // Снимки экранов: ./gradlew :desktop:test -Pscreenshots=true (картинки в build/screenshots).
    systemProperty("screenshots", providers.gradleProperty("screenshots").getOrElse("false"))
    systemProperty("screenshots.dir", layout.buildDirectory.dir("screenshots").get().asFile.path)
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}

/** Номер сборки из CI (на компьютере разработчика — 0). */
val buildNumber = providers.environmentVariable("GITHUB_RUN_NUMBER").getOrElse("0")

compose.desktop {
    application {
        mainClass = "dev.bogjot.music.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8", "-Xmx1g")

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Music"
            packageVersion = "1.0.$buildNumber"
            description = "Музыка: YouTube Music, SoundCloud и Spotify"
            vendor = "BogJot"
            // Только нужные части Java (вся Java — лишние ~100 МБ). Подсказка — задача suggestRuntimeModules,
            // плюс то, что находится только во время работы: шифрование для HTTPS (jdk.crypto.ec) и т.п.
            modules(
                "java.instrument", "java.net.http", "jdk.dynalink", "jdk.httpserver", "jdk.unsupported",
                "jdk.crypto.ec", "java.naming", "java.sql", "java.scripting", "java.logging", "java.management",
                "jdk.charsets",
            )
            // Сюда CI кладёт ffmpeg.exe (resources/windows) — им плеер разбирает звук.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            windows {
                iconFile.set(project.file("icons/music.ico"))
                menuGroup = "Music"
                shortcut = true
                menu = true
                perUserInstall = true
                dirChooser = true
                // Постоянный, чтобы новая версия ставилась поверх старой.
                upgradeUuid = "6f1d7a3e-5b2c-4c8e-9a41-3d2f8b7c9e10"
            }
            linux {
                iconFile.set(project.file("icons/music.png"))
            }
        }
    }
}

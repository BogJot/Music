import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Чтение ссылок Spotify без API: данные берутся со страницы встраиваемого плеера
// (open.spotify.com/embed/...), как это делают многие сервисы. Звук всё равно берётся с YouTube.
plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":sources:api"))
    api(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}

tasks.test {
    // Проверки с настоящим Spotify запускаются только по флагу -Plive=true (в CI).
    systemProperty("live", providers.gradleProperty("live").getOrElse("false"))
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}

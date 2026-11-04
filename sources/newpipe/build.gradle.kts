import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Единственный модуль, который знает про NewPipeExtractor.
// Остальной код видит только интерфейсы из :sources:api.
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
    implementation(libs.newpipe.extractor)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(project(":core:domain"))
    testImplementation(project(":sources:spotify-link"))
}

tasks.test {
    // Проверки с настоящими YouTube/Spotify запускаются только по флагу -Plive=true (в CI).
    systemProperty("live", providers.gradleProperty("live").getOrElse("false"))
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}

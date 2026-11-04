import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Чистая логика без Android: нормализация строк и сопоставление треков.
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
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Аккаунт YouTube Music: чтение «Понравившейся музыки» после входа через Google
// (те же запросы, что делает сайт music.youtube.com).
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
    api(project(":core:domain"))
    api(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    // Для живых проверок: найти id исполнителя через поиск NewPipe.
    testImplementation(project(":sources:newpipe"))
}

tasks.test {
    // Проверки с настоящим YouTube Music и LRCLIB — только по флагу -Plive=true (в CI).
    systemProperty("live", providers.gradleProperty("live").getOrElse("false"))
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}

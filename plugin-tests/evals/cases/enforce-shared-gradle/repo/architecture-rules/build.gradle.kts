plugins {
    `java-library`
}

repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    api("io.github.milczekt1:corral-rules:@CORRAL_VERSION@")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

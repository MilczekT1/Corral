plugins {
    java
}

dependencies {
    testImplementation(testFixtures(project(":testing")))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.3")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.3")
}

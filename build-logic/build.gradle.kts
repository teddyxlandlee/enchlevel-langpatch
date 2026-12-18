plugins {
    `kotlin-dsl`
}

repositories {
    gradlePluginPortal()
    mavenCentral()
    maven("https://maven.hixland.com") {
        name = "Teddy's Maven"
    }
}

dependencies {
//    implementation("xland.gradle:forge-init-injector:4.0.1-alpha.1")
    implementation("com.google.guava:guava:33.8.0-jre")
    implementation("org.ow2.asm:asm:9.11.1")
}

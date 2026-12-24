plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.19"
}

group = "vn.panel"
version = "3.0.0"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

dependencies {
    // Compile against the oldest supported API to preserve the 1.21.11 baseline.
    paperweight.paperDevBundle("1.21.11-R0.1-SNAPSHOT")
    compileOnly("com.google.code.gson:gson:2.13.1")
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.jar {
    archiveFileName.set("KzdtnBOTpl.jar")
    manifest { attributes("paperweight-mappings-namespace" to "mojang") }
}


tasks.register<Zip>("resourcePackZip") {
    from("resourcepack")
    archiveFileName.set("KzdtnBOTpl-ResourcePack.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
}

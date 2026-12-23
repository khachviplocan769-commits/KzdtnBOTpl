plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.19"
}

group = "vn.panel"
version = "3.0.0"

java { toolchain.languageVersion.set(JavaLanguageVersion.of(21)) }

dependencies { paperweight.paperDevBundle("1.21.11-R0.1-SNAPSHOT") }

tasks.withType<JavaCompile> { options.encoding = "UTF-8" }

tasks.jar {
    archiveFileName.set("KzdtnBOTpl.jar")
    manifest { attributes("paperweight-mappings-namespace" to "mojang") }
}

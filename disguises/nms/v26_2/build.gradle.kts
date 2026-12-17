plugins {
    java
    id("io.papermc.paperweight.userdev")
}

// Paper 26.x requires Java 25 at runtime; this module is only ever loaded on such servers.
java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

paperweight.reobfArtifactConfiguration = io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION

dependencies {
    paperweight.paperDevBundle("26.2.build.135-stable")
    compileOnly(project(":disguises:common"))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

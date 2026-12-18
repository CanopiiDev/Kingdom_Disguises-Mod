plugins {
    `java-library`
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

repositories {
    // ModelEngine and MythicMobs APIs: optional at runtime, only used for /kdis mob.
    maven("https://mvn.lumine.io/repository/maven-public/") {
        name = "lumine"
        content {
            includeGroup("io.lumine")
            includeGroup("com.ticxo.modelengine")
        }
    }
}

val paperApi1214 = "io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT"
val paperApi262 = "io.papermc.paper:paper-api:26.2.build.135-stable"
val modelEngine = "com.ticxo.modelengine:ModelEngine:R4.0.9"
val mythic = "io.lumine:Mythic-Dist:5.14.0"

// Classpath used to prove the shared code also compiles against the 26.2 API.
val paperApi262Classpath: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
    }
}

dependencies {
    api(project(":api"))
    compileOnly(paperApi1214)
    compileOnly(modelEngine) { isTransitive = false }
    compileOnly(mythic) { isTransitive = false }
    paperApi262Classpath(paperApi262)
    paperApi262Classpath(project(":api"))
    paperApi262Classpath(modelEngine) { isTransitive = false }
    paperApi262Classpath(mythic) { isTransitive = false }

    testImplementation(paperApi1214)
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

tasks.compileJava {
    options.release.set(21)
}

tasks.compileTestJava {
    options.release.set(21)
}

val compileAgainstPaper262 by tasks.registering(JavaCompile::class) {
    description = "Compiles the shared sources against the Paper 26.2 API to verify compatibility."
    group = "verification"
    source = sourceSets.main.get().java
    classpath = paperApi262Classpath
    destinationDirectory.set(layout.buildDirectory.dir("compat/paper-26.2"))
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    options.release.set(25)
    options.encoding = "UTF-8"
}

tasks.check {
    dependsOn(compileAgainstPaper262)
}

tasks.test {
    useJUnitPlatform()
}

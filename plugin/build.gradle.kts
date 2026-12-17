plugins {
    java
    id("com.gradleup.shadow")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    // The 26.2 adapters are compiled for Java 25. They are only loaded on 26.2 servers (which require
    // Java 25), so the universal jar may contain them even though the rest targets Java 21.
    disableAutoTargetJvm()
}

val paperApi1214 = "io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT"

dependencies {
    compileOnly(paperApi1214)
    implementation(project(":api"))
    implementation(project(":disguises:common"))
    implementation(project(":disguises:nms:v1_21_4")) { isTransitive = false }
    implementation(project(":disguises:nms:v26_2")) { isTransitive = false }
    implementation(project(":npcs:core"))
    implementation(project(":npcs:nms:v1_21_4")) { isTransitive = false }
    implementation(project(":npcs:nms:v26_2")) { isTransitive = false }
    implementation(project(":items"))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

tasks.processResources {
    filteringCharset = "UTF-8"
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.jar {
    enabled = false
}

tasks.shadowJar {
    archiveBaseName.set("KingdomOpnameUtilities")
    archiveClassifier.set("")
    archiveVersion.set(project.version.toString())
    manifest {
        // All bundled code uses Mojang mappings; tells Paper not to remap the jar on load.
        attributes("paperweight-mappings-namespace" to "mojang")
    }
    destinationDirectory.set(rootProject.layout.buildDirectory.dir("libs"))
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

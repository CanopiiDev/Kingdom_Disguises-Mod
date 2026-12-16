plugins {
    java
    id("com.gradleup.shadow")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    // The 26.2 adapter is compiled for Java 25. It is only loaded on 26.2 servers (which require
    // Java 25), so the universal jar may contain it even though the rest targets Java 21.
    disableAutoTargetJvm()
}

dependencies {
    implementation(project(":common"))
    implementation(project(":nms:v1_21_4")) { isTransitive = false }
    implementation(project(":nms:v26_2")) { isTransitive = false }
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
    archiveBaseName.set("KDisguises")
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

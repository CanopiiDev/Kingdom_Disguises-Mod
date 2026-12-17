plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24" apply false
    id("com.gradleup.shadow") version "9.6.1" apply false
}

allprojects {
    version = providers.gradleProperty("version").get()
    // Each part keeps its own group so that projects with the same name (the nms:v1_21_4 adapters
    // of disguises and npcs) are never confused with each other in dependency resolution.
    group = when {
        path.startsWith(":disguises") -> "dev.canopii.kdisguises"
        path.startsWith(":npcs") -> "dev.canopii.kingdomnpcs"
        path.startsWith(":items") -> "dev.canopii.kingdomitems"
        else -> providers.gradleProperty("group").get()
    }

    repositories {
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "papermc"
        }
        mavenCentral {
            content {
                excludeGroupByRegex("io\\.papermc.*")
            }
        }
    }
}

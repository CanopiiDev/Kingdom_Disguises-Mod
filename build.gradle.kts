plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24" apply false
    id("com.gradleup.shadow") version "9.6.1" apply false
}

allprojects {
    group = providers.gradleProperty("group").get()
    version = providers.gradleProperty("version").get()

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

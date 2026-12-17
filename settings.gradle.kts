pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "KingdomOpnameUtilities"

// Shared base class that turns each part into a module of the one plugin.
include("api")

// Disguises (formerly the KDisguises plugin): shared code plus one NMS adapter per Minecraft version.
include("disguises:common")
include("disguises:nms:v1_21_4")
include("disguises:nms:v26_2")

// Cinematic NPCs (formerly KingdomNPCs).
include("npcs:core")
include("npcs:nms:v1_21_4")
include("npcs:nms:v26_2")

// Custom items, MythicMobs bosses and war horns (formerly KingdomItems).
include("items")

// The plugin jar that bundles everything.
include("plugin")

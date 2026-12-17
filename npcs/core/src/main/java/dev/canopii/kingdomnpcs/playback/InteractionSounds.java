package dev.canopii.kingdomnpcs.playback;

import org.bukkit.Material;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.data.type.Door;

import java.util.Locale;

/**
 * Sound keys for block interactions. Vanilla plays these sounds on the client of the player who
 * clicked (and broadcasts them to others), so a recording cannot capture them; playback maps the
 * recorded state change back to the matching vanilla sound key.
 */
final class InteractionSounds {

    record Cue(String key, float pitch) {
    }

    private InteractionSounds() {
    }

    /** The sound for a block going from {@code from} to {@code to}, or null for none. */
    static Cue forChange(BlockData from, BlockData to) {
        if (from == null || to == null || from.getMaterial() != to.getMaterial()) {
            return null;
        }
        Material material = to.getMaterial();
        String name = material.name().toLowerCase(Locale.ROOT);
        if (to instanceof Openable openTo && from instanceof Openable openFrom && openTo.isOpen() != openFrom.isOpen()) {
            if (to instanceof Door && to instanceof Bisected bisected && bisected.getHalf() == Bisected.Half.TOP) {
                return null; // one sound per door, not per half
            }
            String suffix = openTo.isOpen() ? ".open" : ".close";
            if (name.endsWith("_door")) {
                return new Cue("block." + family(name, "door", "wooden_door") + suffix, 1.0f);
            }
            if (name.endsWith("_trapdoor")) {
                return new Cue("block." + family(name, "trapdoor", "wooden_trapdoor") + suffix, 1.0f);
            }
            if (name.endsWith("_fence_gate")) {
                return new Cue("block." + family(name, "fence_gate", "fence_gate") + suffix, 1.0f);
            }
            return null;
        }
        if (to instanceof Powerable powTo && from instanceof Powerable powFrom && powTo.isPowered() != powFrom.isPowered()) {
            if (material == Material.LEVER) {
                return new Cue("block.lever.click", powTo.isPowered() ? 0.6f : 0.5f);
            }
            if (name.endsWith("_button")) {
                String suffix = powTo.isPowered() ? ".click_on" : ".click_off";
                String base = name.startsWith("stone") || name.startsWith("polished_blackstone")
                        ? "stone_button" : family(name, "button", "wooden_button");
                return new Cue("block." + base + suffix, 1.0f);
            }
            if (name.endsWith("_pressure_plate")) {
                String suffix = powTo.isPowered() ? ".click_on" : ".click_off";
                String base = name.startsWith("stone") || name.startsWith("polished_blackstone")
                        || name.contains("weighted") ? "stone_pressure_plate" : family(name, "pressure_plate", "wooden_pressure_plate");
                return new Cue("block." + base + suffix, 1.0f);
            }
        }
        return null;
    }

    private static String family(String name, String kind, String fallback) {
        if (name.startsWith("iron_")) {
            return "iron_" + kind;
        }
        if (name.contains("copper")) {
            return "copper_" + kind;
        }
        if (name.startsWith("cherry_")) {
            return "cherry_wood_" + kind;
        }
        if (name.startsWith("bamboo_")) {
            return "bamboo_wood_" + kind;
        }
        if (name.startsWith("crimson_") || name.startsWith("warped_")) {
            return "nether_wood_" + kind;
        }
        return fallback;
    }

    /** Throw or shoot sound for a projectile entity type key. */
    static Cue forProjectile(String entityType) {
        String type = entityType.startsWith("minecraft:") ? entityType.substring(10) : entityType;
        return switch (type) {
            case "arrow", "spectral_arrow" -> new Cue("entity.arrow.shoot", 1.0f);
            case "snowball" -> new Cue("entity.snowball.throw", 0.5f);
            case "egg" -> new Cue("entity.egg.throw", 0.5f);
            case "ender_pearl" -> new Cue("entity.ender_pearl.throw", 0.5f);
            case "trident" -> new Cue("item.trident.throw", 1.0f);
            case "firework_rocket" -> new Cue("entity.firework_rocket.launch", 1.0f);
            case "potion", "splash_potion", "lingering_potion" -> new Cue("entity.splash_potion.throw", 0.5f);
            case "experience_bottle" -> new Cue("entity.experience_bottle.throw", 0.5f);
            case "wind_charge" -> new Cue("entity.wind_charge.throw", 0.5f);
            case "fishing_bobber" -> new Cue("entity.fishing_bobber.throw", 0.5f);
            default -> null;
        };
    }
}

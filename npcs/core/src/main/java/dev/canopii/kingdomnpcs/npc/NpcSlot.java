package dev.canopii.kingdomnpcs.npc;

import org.bukkit.inventory.EquipmentSlot;

/** Equipment slots of a player NPC. */
public enum NpcSlot {
    MAIN_HAND(EquipmentSlot.HAND),
    OFF_HAND(EquipmentSlot.OFF_HAND),
    HEAD(EquipmentSlot.HEAD),
    CHEST(EquipmentSlot.CHEST),
    LEGS(EquipmentSlot.LEGS),
    FEET(EquipmentSlot.FEET);

    private static final NpcSlot[] VALUES = values();

    private final EquipmentSlot bukkit;

    NpcSlot(EquipmentSlot bukkit) {
        this.bukkit = bukkit;
    }

    public EquipmentSlot bukkit() {
        return bukkit;
    }

    public static NpcSlot byId(int id) {
        if (id < 0 || id >= VALUES.length) {
            throw new IllegalArgumentException("Unknown equipment slot id " + id);
        }
        return VALUES[id];
    }

    public static NpcSlot fromBukkit(EquipmentSlot slot) {
        for (NpcSlot value : VALUES) {
            if (value.bukkit == slot) {
                return value;
            }
        }
        return null;
    }

    public static NpcSlot parse(String text) {
        return switch (text.toLowerCase(java.util.Locale.ROOT)) {
            case "hand", "mainhand", "main_hand", "main" -> MAIN_HAND;
            case "offhand", "off_hand", "off" -> OFF_HAND;
            case "head", "helmet" -> HEAD;
            case "chest", "chestplate" -> CHEST;
            case "legs", "leggings" -> LEGS;
            case "feet", "boots" -> FEET;
            default -> null;
        };
    }
}

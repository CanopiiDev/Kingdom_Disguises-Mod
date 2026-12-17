package dev.canopii.kingdomnpcs.npc;

import org.bukkit.inventory.ItemStack;

import java.util.Base64;

/** Item (de)serialisation with Paper's version-tagged byte format. */
public final class Items {

    public static final byte[] EMPTY = new byte[0];

    private Items() {
    }

    public static byte[] toBytes(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
            return EMPTY;
        }
        return item.serializeAsBytes();
    }

    /** Never null; returns an empty stack for empty or unreadable data. */
    public static ItemStack fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return ItemStack.empty();
        }
        try {
            return ItemStack.deserializeBytes(bytes);
        } catch (RuntimeException e) {
            return ItemStack.empty();
        }
    }

    public static boolean isEmpty(byte[] bytes) {
        return bytes == null || bytes.length == 0;
    }

    public static String toBase64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes == null ? EMPTY : bytes);
    }

    public static byte[] fromBase64(String text) {
        return text == null || text.isEmpty() ? EMPTY : Base64.getDecoder().decode(text);
    }

    public static String describe(byte[] bytes) {
        if (isEmpty(bytes)) {
            return "nothing";
        }
        ItemStack item = fromBytes(bytes);
        if (item.isEmpty()) {
            return "unknown item";
        }
        return item.getAmount() + "x " + item.getType().getKey().getKey();
    }
}

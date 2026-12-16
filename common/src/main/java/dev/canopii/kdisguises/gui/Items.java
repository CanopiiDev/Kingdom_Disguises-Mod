package dev.canopii.kdisguises.gui;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.canopii.kdisguises.model.SkinTexture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Item factories for menus.
 */
public final class Items {

    private Items() {
    }

    public static ItemStack named(Material material, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(plain(name));
            meta.lore(lore.stream().map(Items::plain).toList());
            meta.addItemFlags(ItemFlag.values());
        });
        return item;
    }

    public static ItemStack glow(ItemStack item, boolean glow) {
        if (glow) {
            item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        }
        return item;
    }

    /** A player head showing a skin texture. */
    public static ItemStack head(SkinTexture texture, Component name, List<Component> lore) {
        ItemStack item = named(Material.PLAYER_HEAD, name, lore);
        if (texture != null) {
            item.editMeta(SkullMeta.class, meta -> {
                String seed = texture.skinHash().orElse(texture.value());
                UUID id = UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
                PlayerProfile profile = Bukkit.createProfile(id, "kdis_skin");
                profile.setProperty(new ProfileProperty("textures", texture.value(), texture.signature()));
                meta.setPlayerProfile(profile);
            });
        }
        return item;
    }

    public static ItemStack filler() {
        return named(Material.GRAY_STAINED_GLASS_PANE, Component.text(" "), List.of());
    }

    /** Menu text is never italic unless explicitly styled. */
    private static Component plain(Component component) {
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}

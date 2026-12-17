package dev.canopii.kingdomitems.warhorn;

import dev.canopii.kingdomitems.Text;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * War horns: goat horns that play a sound from the resource pack for every player on the server
 * (or in the same world), at full volume wherever they are.
 */
public final class WarhornManager implements Listener {

    public enum Scope { SERVER, WORLD }

    public enum BroadcastMode { CHAT, ACTIONBAR, TITLE, NONE }

    private final Plugin plugin;
    private final NamespacedKey key;
    private final Map<String, Warhorn> horns = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private Scope scope = Scope.SERVER;
    private BroadcastMode broadcastMode = BroadcastMode.CHAT;
    private Sound.Source source = Sound.Source.MASTER;

    public WarhornManager(Plugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "warhorn");
    }

    // ------------------------------------------------------------------ config

    public void load(File file) {
        Logger log = plugin.getLogger();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        scope = parseEnum(Scope.class, yaml.getString("settings.scope", "server"), Scope.SERVER, "settings.scope", log);
        broadcastMode = parseEnum(BroadcastMode.class, yaml.getString("settings.broadcast", "chat"),
                BroadcastMode.CHAT, "settings.broadcast", log);
        source = parseEnum(Sound.Source.class, yaml.getString("settings.sound-category", "master"),
                Sound.Source.MASTER, "settings.sound-category", log);
        horns.clear();
        ConfigurationSection section = yaml.getConfigurationSection("horns");
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection s = section.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            String sound = s.getString("sound", "");
            try {
                Key.key(sound);
            } catch (InvalidKeyException e) {
                log.warning("warhorns.yml: " + id + ": '" + sound + "' is not a valid sound key, skipped");
                continue;
            }
            Float cmd = s.isSet("custom-model-data") ? (float) s.getDouble("custom-model-data") : null;
            String key = id.toLowerCase(Locale.ROOT);
            horns.put(key, new Warhorn(key,
                    s.getString("name", "<gold>Oorlogshoorn"),
                    s.getStringList("lore"),
                    sound,
                    (float) s.getDouble("volume", 1.0),
                    (float) s.getDouble("pitch", 1.0),
                    Math.max(0, s.getInt("cooldown", 30)),
                    s.getString("broadcast", ""),
                    s.getString("item-model", null),
                    cmd));
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E fallback, String path, Logger log) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warning("warhorns.yml: " + path + ": unknown value '" + value + "', using " + fallback.name().toLowerCase(Locale.ROOT));
            return fallback;
        }
    }

    public Collection<Warhorn> horns() {
        return horns.values();
    }

    public Warhorn get(String id) {
        return id == null ? null : horns.get(id.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ items

    @SuppressWarnings("deprecation") // HIDE_ADDITIONAL_TOOLTIP: still works on 1.21.4 and 26.2
    public ItemStack createItem(Warhorn horn) {
        ItemStack stack = new ItemStack(Material.GOAT_HORN);
        ItemMeta meta = stack.getItemMeta();
        meta.itemName(Text.parse(horn.name()));
        List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
        horn.lore().forEach(line -> lore.add(Text.lore(line)));
        meta.lore(lore);
        // Hides the vanilla instrument line ("Ponder" etc.), which this horn does not play.
        meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, horn.id());
        if (horn.itemModel() != null && !horn.itemModel().isBlank()) {
            NamespacedKey model = NamespacedKey.fromString(horn.itemModel());
            if (model != null) {
                meta.setItemModel(model);
            }
        }
        if (horn.customModelData() != null) {
            CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setFloats(List.of(horn.customModelData()));
            meta.setCustomModelDataComponent(cmd);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    public void give(Player to, Warhorn horn) {
        to.getInventory().addItem(createItem(horn)).values()
                .forEach(left -> to.getWorld().dropItemNaturally(to.getLocation(), left));
    }

    /** The war horn an item stands for, or {@code null}. */
    public Warhorn hornOf(ItemStack item) {
        if (item == null || item.getType() != Material.GOAT_HORN || !item.hasItemMeta()) {
            return null;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return get(id);
    }

    // ------------------------------------------------------------------ blowing

    /**
     * Plays the horn for everyone in range.
     *
     * @param world  the world it is blown in (used with scope {@code world}); {@code null} = all
     * @param byName who blew it, for the broadcast
     * @return how many players heard it
     */
    public int blow(Warhorn horn, World world, String byName) {
        Sound sound = Sound.sound(Key.key(horn.sound()), source, horn.volume(), horn.pitch());
        List<Player> listeners = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (scope == Scope.WORLD && world != null && !p.getWorld().equals(world)) {
                continue;
            }
            listeners.add(p);
        }
        for (Player p : listeners) {
            // Emitter.self(): the sound follows the listener, so it is equally loud everywhere.
            p.playSound(sound, Sound.Emitter.self());
        }
        if (!horn.broadcast().isBlank() && broadcastMode != BroadcastMode.NONE) {
            var message = Text.parse(horn.broadcast(), Placeholder.unparsed("player", byName),
                    Placeholder.parsed("horn", horn.name()));
            for (Player p : listeners) {
                switch (broadcastMode) {
                    case CHAT -> p.sendMessage(message);
                    case ACTIONBAR -> p.sendActionBar(message);
                    case TITLE -> p.showTitle(Title.title(net.kyori.adventure.text.Component.empty(), message,
                            Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(3), Duration.ofMillis(750))));
                    case NONE -> {
                    }
                }
            }
            if (broadcastMode != BroadcastMode.NONE) {
                Bukkit.getConsoleSender().sendMessage(message);
            }
        }
        return listeners.size();
    }

    /** Seconds left before the player can blow this horn again (0 = ready). */
    public long secondsLeft(Player player, Warhorn horn) {
        Long until = cooldowns.getOrDefault(player.getUniqueId(), Map.of()).get(horn.id());
        if (until == null) {
            return 0;
        }
        long ms = until - System.currentTimeMillis();
        return ms <= 0 ? 0 : (ms + 999) / 1000;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Warhorn horn = hornOf(event.getItem());
        if (horn == null) {
            return;
        }
        // Another plugin (protection, minigame, ...) forbade using items here.
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        // We play our own sound; the vanilla goat horn must not play its instrument.
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);
        if (denied) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission("kingdomitems.warhorn.use")) {
            Text.send(player, "<red>Je mag geen oorlogshoorns gebruiken.");
            return;
        }
        long left = secondsLeft(player, horn);
        if (left > 0) {
            player.sendActionBar(Text.parse("<red>Deze hoorn kan over " + left + " seconden weer."));
            return;
        }
        if (horn.cooldownSeconds() > 0) {
            cooldowns.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>())
                    .put(horn.id(), System.currentTimeMillis() + horn.cooldownSeconds() * 1000L);
            player.setCooldown(Material.GOAT_HORN, horn.cooldownSeconds() * 20);
        }
        blow(horn, player.getWorld(), player.getName());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Map<String, Long> map = cooldowns.get(event.getPlayer().getUniqueId());
        if (map != null) {
            long now = System.currentTimeMillis();
            map.values().removeIf(until -> until <= now);
            if (map.isEmpty()) {
                cooldowns.remove(event.getPlayer().getUniqueId());
            }
        }
    }
}

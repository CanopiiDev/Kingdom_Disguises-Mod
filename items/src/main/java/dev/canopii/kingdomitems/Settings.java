package dev.canopii.kingdomitems;

import dev.canopii.kingdomitems.bosses.BossService;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Values from {@code config.yml}. */
public record Settings(boolean setItemName, Map<String, String> categoryNames, List<Pattern> bossInclude,
                       List<Pattern> bossExclude, Map<String, Material> bossIcons, int spawnRange) {

    public static Settings load(FileConfiguration c, Logger log) {
        Map<String, String> names = new java.util.LinkedHashMap<>();
        ConfigurationSection cats = c.getConfigurationSection("categories");
        if (cats != null) {
            for (String k : cats.getKeys(false)) {
                names.put(k.toLowerCase(Locale.ROOT), cats.getString(k));
            }
        }
        Map<String, Material> icons = new HashMap<>();
        ConfigurationSection ic = c.getConfigurationSection("bosses.icons");
        if (ic != null) {
            for (String k : ic.getKeys(false)) {
                Material m = Material.matchMaterial(ic.getString(k, ""));
                if (m == null || !m.isItem()) {
                    log.warning("config.yml: bosses.icons." + k + ": unknown item '" + ic.getString(k) + "'");
                } else {
                    icons.put(k.toLowerCase(Locale.ROOT), m);
                }
            }
        }
        return new Settings(c.getBoolean("items.set-name", true), names,
                patterns(c.getStringList("bosses.include"), "bosses.include", log),
                patterns(c.getStringList("bosses.exclude"), "bosses.exclude", log),
                icons, Math.max(1, Math.min(200, c.getInt("bosses.spawn-range", 40))));
    }

    private static List<Pattern> patterns(List<String> raw, String path, Logger log) {
        List<Pattern> out = new ArrayList<>();
        for (String r : raw) {
            try {
                out.add(Pattern.compile(r, Pattern.CASE_INSENSITIVE));
            } catch (PatternSyntaxException e) {
                log.warning("config.yml: " + path + ": invalid pattern '" + r + "': " + e.getDescription());
            }
        }
        return out;
    }

    /** Menu name of a category: from config, or the id with a capital letter. */
    public String categoryName(String category) {
        String name = categoryNames.get(category.toLowerCase(Locale.ROOT));
        if (name != null) {
            return name;
        }
        return "<white>" + Character.toUpperCase(category.charAt(0)) + category.substring(1).replace('_', ' ');
    }

    /** Whether a mob type may be listed and spawned. */
    public boolean bossAllowed(String id) {
        if (!bossInclude.isEmpty() && bossInclude.stream().noneMatch(p -> p.matcher(id).find())) {
            return false;
        }
        return bossExclude.stream().noneMatch(p -> p.matcher(id).find());
    }

    public Material bossIcon(BossService.MobInfo mob) {
        Material m = bossIcons.get(mob.id().toLowerCase(Locale.ROOT));
        if (m != null) {
            return m;
        }
        Material egg = Material.matchMaterial(mob.entityType() + "_spawn_egg");
        return egg != null && egg.isItem() ? egg : Material.ZOMBIE_HEAD;
    }
}

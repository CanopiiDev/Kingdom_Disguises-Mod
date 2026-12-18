package dev.canopii.kdisguises.mob.mythic;

import dev.canopii.kdisguises.mob.MobSkills;
import dev.canopii.kdisguises.mob.MythicMobModels;
import io.lumine.mythic.api.mobs.MythicMob;
import io.lumine.mythic.bukkit.MythicBukkit;
import org.bukkit.Bukkit;

import java.util.Map;
import java.util.TreeMap;

/**
 * Reads mob models from MythicMobs. Only loaded when the MythicMobs plugin is enabled.
 */
public final class MythicMobsModels implements MythicMobModels {

    @Override
    public Map<String, String> mobModels() {
        if (!Bukkit.getPluginManager().isPluginEnabled("MythicMobs")) {
            return Map.of();
        }
        Map<String, String> result = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (MythicMob mob : MythicBukkit.inst().getMobManager().getMobTypes()) {
            MobSkills.modelId(mob.getConfig().getStringList("Skills"))
                    .ifPresent(model -> result.put(mob.getInternalName(), model));
        }
        return result;
    }
}

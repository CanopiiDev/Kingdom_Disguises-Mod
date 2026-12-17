package dev.canopii.kingdomitems.bosses;

import io.lumine.mythic.api.mobs.MythicMob;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.ActiveMob;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Bosses through the MythicMobs API. This class is only loaded when MythicMobs is enabled, so the
 * plugin still starts without it.
 */
public final class MythicBossService implements BossService {

    private final Predicate<String> allowed;
    private final Logger logger;

    public MythicBossService(Predicate<String> allowed, Logger logger) {
        this.allowed = allowed;
        this.logger = logger;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public List<MobInfo> mobs(String filter) {
        String q = filter == null ? "" : filter.toLowerCase(Locale.ROOT);
        List<MobInfo> out = new ArrayList<>();
        for (MythicMob mob : MythicBukkit.inst().getMobManager().getMobTypes()) {
            String id = mob.getInternalName();
            if (!allowed.test(id)) {
                continue;
            }
            String name = displayName(mob);
            if (!q.isEmpty() && !id.toLowerCase(Locale.ROOT).contains(q)
                    && !name.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            out.add(new MobInfo(id, name, entityType(mob), health(mob)));
        }
        out.sort(Comparator.comparing(m -> m.id().toLowerCase(Locale.ROOT)));
        return out;
    }

    private static String displayName(MythicMob mob) {
        try {
            return mob.getDisplayName() == null ? "" : mob.getDisplayName().get();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static String entityType(MythicMob mob) {
        try {
            String type = mob.getEntityTypeString();
            return type == null ? "?" : type.toLowerCase(Locale.ROOT);
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private static double health(MythicMob mob) {
        try {
            return mob.getHealth() == null ? 0 : mob.getHealth().get();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    @Override
    public boolean exists(String id) {
        return allowed.test(id) && MythicBukkit.inst().getMobManager().getMythicMob(id).isPresent();
    }

    @Override
    public int spawn(String id, Location location, int amount) {
        if (!exists(id)) {
            return 0;
        }
        int spawned = 0;
        for (int i = 0; i < amount; i++) {
            try {
                ActiveMob mob = MythicBukkit.inst().getMobManager().spawnMob(id, location);
                if (mob != null) {
                    spawned++;
                }
            } catch (RuntimeException e) {
                logger.warning("MythicMobs could not spawn " + id + ": " + e);
                break;
            }
        }
        return spawned;
    }
}

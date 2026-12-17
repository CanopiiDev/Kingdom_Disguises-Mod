package dev.canopii.kingdomitems.bosses;

import org.bukkit.Location;

import java.util.List;

/** Spawns bosses and other mobs from a mob plugin. */
public interface BossService {

    /** What the menus show about a mob type. */
    record MobInfo(String id, String displayName, String entityType, double health) {
    }

    boolean available();

    /** Mob types whose id or name contains the filter (empty = all), sorted by id. */
    List<MobInfo> mobs(String filter);

    boolean exists(String id);

    /**
     * Spawns mobs.
     *
     * @return how many were spawned
     */
    int spawn(String id, Location location, int amount);

    /** Used when no supported mob plugin is installed. */
    BossService NONE = new BossService() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public List<MobInfo> mobs(String filter) {
            return List.of();
        }

        @Override
        public boolean exists(String id) {
            return false;
        }

        @Override
        public int spawn(String id, Location location, int amount) {
            return 0;
        }
    };
}

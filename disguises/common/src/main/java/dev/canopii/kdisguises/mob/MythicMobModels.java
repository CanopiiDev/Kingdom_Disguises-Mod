package dev.canopii.kdisguises.mob;

import java.util.Map;

/**
 * MythicMobs mobs that wear a ModelEngine model, so {@code /kdis mob} also accepts boss names.
 */
public interface MythicMobModels {

    /** Used when MythicMobs is not installed. */
    MythicMobModels NONE = Map::of;

    /** MythicMobs mob id to model id, for every mob with a {@code model{...}} skill. */
    Map<String, String> mobModels();
}

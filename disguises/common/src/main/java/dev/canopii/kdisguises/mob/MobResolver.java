package dev.canopii.kdisguises.mob;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Turns what a user typed into a model id: either a ModelEngine model id or the name of a
 * MythicMobs mob that wears a model. Model ids win when both match.
 */
public final class MobResolver {

    /** A resolved input: the model to show and, if it came from a MythicMobs mob, that mob. */
    public record Resolved(String modelId, String mythicMob) {
    }

    private final MobModels models;
    private final MythicMobModels mythic;

    public MobResolver(MobModels models, MythicMobModels mythic) {
        this.models = models;
        this.mythic = mythic;
    }

    public MobModels models() {
        return models;
    }

    public Optional<Resolved> resolve(String input) {
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        if (models.exists(trimmed)) {
            return Optional.of(new Resolved(trimmed, null));
        }
        for (String id : models.modelIds()) {
            if (id.equalsIgnoreCase(trimmed)) {
                return Optional.of(new Resolved(id, null));
            }
        }
        for (Map.Entry<String, String> entry : mythic.mobModels().entrySet()) {
            if (entry.getKey().equalsIgnoreCase(trimmed)) {
                String model = entry.getValue();
                for (String id : models.modelIds()) {
                    if (id.equalsIgnoreCase(model)) {
                        model = id;
                        break;
                    }
                }
                return Optional.of(new Resolved(model, entry.getKey()));
            }
        }
        return Optional.empty();
    }

    /** Model ids followed by MythicMobs mobs with a model, for tab completion. */
    public List<String> suggestions() {
        List<String> result = new ArrayList<>(new TreeSet<>(models.modelIds()));
        Collection<String> mobs = new TreeSet<>(mythic.mobModels().keySet());
        for (String mob : mobs) {
            if (!result.contains(mob)) {
                result.add(mob);
            }
        }
        return result;
    }
}

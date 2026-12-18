package dev.canopii.kdisguises.mob;

import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;

/**
 * Shows a model plugin's model in place of a player. The only implementation that does anything
 * is the ModelEngine one; {@link #NONE} is used when ModelEngine is not installed.
 */
public interface MobModels {

    /** Used when no supported model plugin is installed. */
    MobModels NONE = new MobModels() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public Collection<String> modelIds() {
            return List.of();
        }

        @Override
        public boolean exists(String modelId) {
            return false;
        }

        @Override
        public boolean show(Player player, String modelId) {
            return false;
        }

        @Override
        public void hide(Player player, String modelId) {
        }
    };

    /** True if the model plugin is installed and enabled. */
    boolean available();

    /** Every loaded model id. */
    Collection<String> modelIds();

    /** True if a model with exactly this id is loaded. */
    boolean exists(String modelId);

    /**
     * Shows {@code modelId} instead of the player for everyone else.
     *
     * @return false if the model is not loaded (yet)
     */
    boolean show(Player player, String modelId);

    /** Removes a model shown with {@link #show}; does nothing if it is not shown. */
    void hide(Player player, String modelId);
}

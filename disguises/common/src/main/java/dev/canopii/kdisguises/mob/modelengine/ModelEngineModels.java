package dev.canopii.kdisguises.mob.modelengine;

import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import dev.canopii.kdisguises.mob.MobModels;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;

/**
 * ModelEngine 4 implementation. Only loaded when the ModelEngine plugin is enabled, so the
 * ModelEngine classes are never touched on servers without it.
 */
public final class ModelEngineModels implements MobModels {

    @Override
    public boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("ModelEngine");
    }

    @Override
    public Collection<String> modelIds() {
        if (!available()) {
            return List.of();
        }
        return List.copyOf(ModelEngineAPI.getAPI().getModelRegistry().getOrderedId());
    }

    @Override
    public boolean exists(String modelId) {
        return available() && ModelEngineAPI.getBlueprint(modelId) != null;
    }

    @Override
    public boolean show(Player player, String modelId) {
        if (!exists(modelId)) {
            return false;
        }
        ModeledEntity modeled = ModelEngineAPI.getOrCreateModeledEntity(player);
        ActiveModel model = ModelEngineAPI.createActiveModel(modelId);
        if (model == null) {
            return false;
        }
        modeled.removeModel(modelId).ifPresent(ActiveModel::destroy);
        // false: keep the player's own hitbox, the model is only what others see.
        modeled.addModel(model, false);
        modeled.setBaseEntityVisible(false);
        return true;
    }

    @Override
    public void hide(Player player, String modelId) {
        if (!available()) {
            return;
        }
        ModeledEntity modeled = ModelEngineAPI.getModeledEntity(player);
        if (modeled == null) {
            return;
        }
        modeled.removeModel(modelId).ifPresent(ActiveModel::destroy);
        if (modeled.getModels().isEmpty()) {
            modeled.setBaseEntityVisible(true);
            ModelEngineAPI.removeModeledEntity(player);
        }
    }
}

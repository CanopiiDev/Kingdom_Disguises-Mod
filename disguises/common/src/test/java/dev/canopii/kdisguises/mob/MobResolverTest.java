package dev.canopii.kdisguises.mob;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobResolverTest {

    /** Fake model plugin with a fixed set of loaded models. */
    private record FakeModels(List<String> ids) implements MobModels {
        @Override
        public boolean available() {
            return true;
        }

        @Override
        public Collection<String> modelIds() {
            return ids;
        }

        @Override
        public boolean exists(String modelId) {
            return ids.contains(modelId);
        }

        @Override
        public boolean show(Player player, String modelId) {
            return exists(modelId);
        }

        @Override
        public void hide(Player player, String modelId) {
        }
    }

    @Test
    void readsModelIdFromMythicSkills() {
        assertEquals(Optional.of("wendigo"), MobSkills.modelId(List.of(
                "- skill{s=Roar} @self ~onSpawn",
                "- model{mid=wendigo;n=true} @self ~onSpawn")));
        assertEquals(Optional.of("cerberus"), MobSkills.modelId(List.of("- MODEL{ m = cerberus } @self ~onSpawn")));
        assertEquals(Optional.of("tiamat"), MobSkills.modelId(List.of("model{modelid=\"tiamat\";drive=true}")));
        assertEquals(Optional.of("nil"), MobSkills.modelId(List.of("- model{model=nil}")));
        assertEquals(Optional.empty(), MobSkills.modelId(List.of("- modelpart{mid=x;pid=y} @self",
                "- model{n=true} @self")));
        assertEquals(Optional.empty(), MobSkills.modelId(null));
    }

    @Test
    void resolvesModelIdsAndMythicMobNames() {
        MobResolver resolver = new MobResolver(new FakeModels(List.of("littleroom_wendigo", "Cerberus")),
                () -> Map.of("WendigoBoss", "littleroom_wendigo", "Ghost", "missing_model"));

        assertEquals(new MobResolver.Resolved("littleroom_wendigo", null),
                resolver.resolve("littleroom_wendigo").orElseThrow());
        assertEquals(new MobResolver.Resolved("Cerberus", null), resolver.resolve("cerberus").orElseThrow());
        assertEquals(new MobResolver.Resolved("littleroom_wendigo", "WendigoBoss"),
                resolver.resolve(" wendigoboss ").orElseThrow());
        // A MythicMobs mob whose model isn't loaded still resolves, so the caller can explain why.
        assertEquals(new MobResolver.Resolved("missing_model", "Ghost"), resolver.resolve("Ghost").orElseThrow());
        assertTrue(resolver.resolve("dragon").isEmpty());
        assertTrue(resolver.resolve("  ").isEmpty());

        assertEquals(List.of("Cerberus", "littleroom_wendigo", "Ghost", "WendigoBoss"), resolver.suggestions());
    }
}

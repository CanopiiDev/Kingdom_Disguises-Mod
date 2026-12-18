package dev.canopii.kdisguises.storage;

import dev.canopii.kdisguises.TestTextures;
import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinGroup;
import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.model.SkinTexture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataStoreTest {

    private static final Logger LOGGER = Logger.getLogger("test");

    private static DataStore store(Path dir) {
        DataStore store = new DataStore(dir, Duration.ofMillis(10), true, LOGGER);
        store.load();
        return store;
    }

    private static SkinTexture texture() {
        return new SkinTexture(TestTextures.value("aa11", false), "sig", SkinModel.CLASSIC);
    }

    @Test
    void roundTripsEveryDataSet(@TempDir Path dir) {
        UUID owner = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        DataStore store = store(dir);
        store.putSkin(new SavedSkin("knight", "Knight", owner, texture(), "url:https://x", 1L));
        store.putGroup(new SkinGroup("medieval", "Medieval", owner, List.of("knight"), 2L));
        store.putPreset(DisguisePreset.empty("guard", "Guard", owner).toBuilder()
                .skinRef("knight").username("Guard_01").nametag("<red><name>").mob("wendigo")
                .metadata("team", "red").build());
        store.putDisguise(new ActiveDisguise(target, "Guard_01", texture(), "saved:knight", null, null, "<gold><name>",
                "cerberus", "guard", 3L));
        store.shutdown();

        DataStore reloaded = store(dir);
        assertEquals("Knight", reloaded.skin("knight").orElseThrow().name());
        assertEquals(texture(), reloaded.skin("knight").orElseThrow().texture());
        assertEquals(List.of("knight"), reloaded.group("medieval").orElseThrow().skinIds());
        DisguisePreset preset = reloaded.preset("guard").orElseThrow();
        assertEquals("knight", preset.skinRef());
        assertEquals("Guard_01", preset.username());
        assertEquals(Map.of("team", "red"), preset.metadata());
        assertEquals("wendigo", preset.mob());
        ActiveDisguise disguise = reloaded.storedDisguise(target).orElseThrow();
        assertEquals("Guard_01", disguise.username());
        assertEquals("<gold><name>", disguise.tabName());
        assertEquals("cerberus", disguise.mob());
        reloaded.shutdown();
    }

    @Test
    void readsFilesWrittenBeforeMobDisguisesExisted(@TempDir Path dir) throws Exception {
        UUID target = UUID.randomUUID();
        Files.writeString(dir.resolve("presets.json"), """
                [{"id": "guard", "name": "Guard", "username": "Guard_01", "shared": true,
                  "metadata": {}, "createdAt": 1, "updatedAt": 2}]
                """);
        Files.writeString(dir.resolve("disguises.json"), """
                [{"target": "%s", "username": "Guard_01", "appliedAt": 3}]
                """.formatted(target));
        DataStore store = store(dir);
        DisguisePreset preset = store.preset("guard").orElseThrow();
        assertEquals("Guard_01", preset.username());
        assertNull(preset.mob());
        assertTrue(preset.isApplicable());
        ActiveDisguise disguise = store.storedDisguise(target).orElseThrow();
        assertNull(disguise.mob());
        assertFalse(disguise.isEmpty());
        assertFalse(ActiveDisguise.empty(target).withMob("wendigo").isEmpty());
        store.shutdown();
    }

    @Test
    void removingSkinRemovesGroupReferences(@TempDir Path dir) {
        DataStore store = store(dir);
        store.putSkin(new SavedSkin("a", "a", null, texture(), "x", 1L));
        store.putSkin(new SavedSkin("b", "b", null, texture(), "x", 1L));
        store.putGroup(new SkinGroup("g", "g", null, List.of("a", "b"), 1L));
        store.removeSkin("a");
        assertEquals(List.of("b"), store.group("g").orElseThrow().skinIds());
        store.shutdown();
    }

    @Test
    void fallsBackToBackupWhenFileIsCorrupt(@TempDir Path dir) throws Exception {
        DataStore store = store(dir);
        store.putSkin(new SavedSkin("first", "first", null, texture(), "x", 1L));
        store.flushNow();
        store.putSkin(new SavedSkin("second", "second", null, texture(), "x", 1L));
        store.flushNow();
        store.shutdown();
        assertTrue(Files.exists(dir.resolve("skins.json.bak")));

        Files.writeString(dir.resolve("skins.json"), "{ not json");
        DataStore recovered = store(dir);
        assertTrue(recovered.skin("first").isPresent(), "backup should hold the previous version");
        recovered.shutdown();
    }

    @Test
    void clearDisguisesPersists(@TempDir Path dir) {
        DataStore store = store(dir);
        UUID target = UUID.randomUUID();
        store.putDisguise(ActiveDisguise.empty(target).withUsername("Someone"));
        store.clearDisguises();
        store.shutdown();
        assertFalse(store(dir).storedDisguise(target).isPresent());
    }
}

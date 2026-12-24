package dev.canopii.kingdomnpcs.scene;

import dev.canopii.kingdomnpcs.playback.WorldMode;
import dev.canopii.kingdomnpcs.storage.IoExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SceneStoreTest {

    private static final Logger LOG = Logger.getLogger("test");

    @Test
    void tracksEffectsAndSettingsSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scenes.yml");
        IoExecutor io = new IoExecutor(LOG);
        SceneStore store = new SceneStore(file, io, LOG);
        Scene scene = store.create("battle");
        scene.loop(true);
        scene.rollback(false);
        scene.tracks().add(new Scene.Track("knight", "charge", 20, 1.5, WorldMode.REAL));
        scene.tracks().add(new Scene.Track("battlec1_1", "march", 3, 0.95, WorldMode.NONE, 1.5, 0, -2.25, "battlec1"));
        scene.effects().add(new Scene.Effect(Scene.EffectType.TNT, 40, "world", 10.5, 64, -3.5, 4f, false, 60));
        scene.effects().add(new Scene.Effect(Scene.EffectType.EXPLOSION, 100, "world", 1, 2, 3, 6f, true, 40));
        io.shutdown(5); // let the save of create() finish first
        Files.writeString(file, store.serialise(), StandardCharsets.UTF_8);

        SceneStore loaded = new SceneStore(file, new IoExecutor(LOG), LOG);
        loaded.load();
        Scene back = loaded.get("battle");
        assertTrue(back.loop());
        assertEquals(Boolean.FALSE, back.rollback());
        assertNull(back.hideOnStop());
        assertEquals(scene.tracks(), back.tracks());
        assertEquals(scene.effects(), back.effects());
        assertEquals(java.util.List.of("battlec1"), back.crowds());
        assertEquals(40 + 60 + 20, back.lastEffectTick());
    }

    @Test
    void oldScenesWithoutNewFieldsStillLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scenes.yml");
        Files.writeString(file, """
                scenes:
                  intro:
                    loop: false
                    tracks:
                    - npc: guard
                      recording: walk
                      offset: 0
                      speed: 1.0
                      world: real
                """, StandardCharsets.UTF_8);
        SceneStore store = new SceneStore(file, new IoExecutor(LOG), LOG);
        store.load();
        Scene scene = store.get("intro");
        assertEquals(1, scene.tracks().size());
        Scene.Track track = scene.tracks().get(0);
        assertFalse(track.moved());
        assertNull(track.crowd());
        assertNull(scene.rollback());
        assertTrue(scene.effects().isEmpty());
    }

    @Test
    void badEffectsAreSkipped(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scenes.yml");
        Files.writeString(file, """
                scenes:
                  s:
                    effects:
                    - type: nuke
                      x: 1
                      y: 2
                      z: 3
                      world: world
                    - type: tnt
                      world: world
                    - type: lightning
                      at: 10
                      world: world
                      x: 1
                      y: 2
                      z: 3
                """, StandardCharsets.UTF_8);
        SceneStore store = new SceneStore(file, new IoExecutor(LOG), LOG);
        store.load();
        assertEquals(1, store.get("s").effects().size());
        assertEquals(Scene.EffectType.LIGHTNING, store.get("s").effects().get(0).type());
    }
}

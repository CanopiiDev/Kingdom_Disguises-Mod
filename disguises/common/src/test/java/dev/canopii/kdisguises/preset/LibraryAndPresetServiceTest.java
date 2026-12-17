package dev.canopii.kdisguises.preset;

import dev.canopii.kdisguises.TestTextures;
import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.model.SkinTexture;
import dev.canopii.kdisguises.storage.DataStore;
import dev.canopii.kdisguises.util.UserException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibraryAndPresetServiceTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();

    @TempDir
    Path dir;
    private DataStore store;
    private LibraryService library;
    private PresetService presets;

    @BeforeEach
    void setUp() {
        store = new DataStore(dir, Duration.ofSeconds(5), false, Logger.getLogger("test"));
        store.load();
        library = new LibraryService(store, () -> 2, () -> 3);
        presets = new PresetService(store, () -> 1);
    }

    @AfterEach
    void tearDown() {
        store.shutdown();
    }

    private static SkinTexture texture(String hash) {
        return new SkinTexture(TestTextures.value(hash, false), "sig", SkinModel.CLASSIC);
    }

    private static String key(Runnable action) {
        return assertThrows(UserException.class, action::run).messageKey();
    }

    @Test
    void skinNamesAreCaseInsensitiveAndUnique() {
        library.addSkin("Knight", ALICE, false, texture("01"), "test");
        assertTrue(library.skin("KNIGHT").isPresent());
        assertEquals("library.skin-exists", key(() -> library.addSkin("knight", BOB, false, texture("02"), "test")));
        assertEquals("library.invalid-name", key(() -> library.addSkin("bad name!", ALICE, false, texture("03"), "t")));
    }

    @Test
    void enforcesPerPlayerSkinLimitUnlessBypassed() {
        library.addSkin("a", ALICE, false, texture("01"), "t");
        library.addSkin("b", ALICE, false, texture("02"), "t");
        assertEquals("library.skin-limit", key(() -> library.addSkin("c", ALICE, false, texture("03"), "t")));
        library.addSkin("c", ALICE, true, texture("03"), "t");
        library.addSkin("d", BOB, false, texture("04"), "t");
    }

    @Test
    void onlyOwnerOrAdminCanRemove() {
        library.addSkin("a", ALICE, false, texture("01"), "t");
        assertEquals("library.not-owner", key(() -> library.removeSkin("a", BOB, false)));
        library.removeSkin("a", BOB, true);
        assertFalse(library.skin("a").isPresent());
    }

    @Test
    void groupsReferenceSkinsWithoutCopyingThem() {
        library.addSkin("a", ALICE, false, texture("01"), "t");
        library.addSkin("b", ALICE, false, texture("02"), "t");
        library.createGroup("Heroes", ALICE);
        library.createGroup("Villains", ALICE);
        library.addToGroup("a", "heroes", ALICE, false);
        library.addToGroup("a", "villains", ALICE, false);
        assertEquals("group.already-contains", key(() -> library.addToGroup("a", "heroes", ALICE, false)));
        assertEquals(List.of("b"), library.ungroupedSkins().stream().map(s -> s.id()).toList());
        assertEquals(2, library.groupsContaining("a").size());
        assertEquals(2, store.skins().size(), "groups must not duplicate skins");

        library.moveSkin("a", "heroes", "villains", ALICE, false);
        assertFalse(library.requireGroup("heroes").contains("a"));
        assertTrue(library.requireGroup("villains").contains("a"));

        assertEquals("group.not-found", key(() -> library.requireGroup("nope")));
        assertEquals("group.not-owner", key(() -> library.deleteGroup("heroes", BOB, false)));
    }

    @Test
    void renameGroupKeepsMembers() {
        library.addSkin("a", ALICE, false, texture("01"), "t");
        library.createGroup("Old", ALICE);
        library.addToGroup("a", "old", ALICE, false);
        library.renameGroup("old", "New", ALICE, false);
        assertFalse(library.group("old").isPresent());
        assertTrue(library.requireGroup("new").contains("a"));
    }

    @Test
    void groupLimitApplies() {
        library.createGroup("g1", ALICE);
        library.createGroup("g2", ALICE);
        library.createGroup("g3", ALICE);
        assertEquals("group.limit", key(() -> library.createGroup("g4", ALICE)));
    }

    @Test
    void presetsAreOwnerScopedUnlessShared() {
        DisguisePreset preset = presets.create("Guard", ALICE, false,
                ActiveDisguise.empty(ALICE).withUsername("Guard_01").withTexture(texture("01"), "player:x"));
        assertEquals("Guard_01", preset.username());
        assertEquals("player:x", preset.metadata().get("skin-source"));

        assertEquals("preset.not-found", key(() -> presets.requireUsable("guard", BOB, false)));
        presets.save(preset.toBuilder().shared(true).build());
        presets.requireUsable("guard", BOB, false);
        assertEquals("preset.not-owner", key(() -> presets.requireEditable("guard", BOB, false)));
        presets.requireEditable("guard", BOB, true);

        assertEquals("preset.limit", key(() -> presets.create("Other", ALICE, false, null)));
        presets.delete("guard", ALICE, false);
        assertTrue(presets.find("guard").isEmpty());
    }

    @Test
    void presetSkinReferenceFollowsLibrary() {
        library.addSkin("knight", ALICE, false, texture("01"), "t");
        DisguisePreset preset = presets.save(DisguisePreset.empty("p", "p", ALICE).toBuilder().skinRef("knight").build());
        ActiveDisguise disguise = presets.toDisguise(preset, BOB);
        assertEquals(texture("01"), disguise.texture());
        assertEquals("saved:knight", disguise.skinLabel());
        assertEquals(List.of(preset), presets.usingSkin("knight"));

        library.removeSkin("knight", ALICE, false);
        assertNull(presets.toDisguise(preset, BOB).texture());
    }
}

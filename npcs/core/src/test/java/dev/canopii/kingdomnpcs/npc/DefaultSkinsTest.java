package dev.canopii.kingdomnpcs.npc;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DefaultSkinsTest {

    @Test
    void uuidsSelectTheRequestedDefaultSkin() {
        for (int i = 0; i < DefaultSkins.SKIN_COUNT; i++) {
            UUID id = DefaultSkins.uuidFor(i);
            assertEquals(i, DefaultSkins.indexOf(id), "skin " + i);
            assertEquals(2, id.version(), "version 2: can never be a real Mojang account");
        }
    }

    @Test
    void steveAndAlexMatchVanilla() {
        assertEquals(DefaultSkins.STEVE_INDEX,
                DefaultSkins.indexOf(DefaultSkins.uuidFor(DefaultSkins.STEVE_INDEX)));
        assertNotEquals(DefaultSkins.STEVE_INDEX, DefaultSkins.ALEX_INDEX);
    }

    @Test
    void npcNamesAreValidated() {
        assertTrue(Npc.validName("guard_1"));
        assertFalse(Npc.validName("Bad Name"));
        assertFalse(Npc.validName(""));
        assertEquals("guard", Npc.normalise("Guard"));
    }

    @org.junit.jupiter.api.Test
    void everyDefaultSkinIndexGetsAMatchingUuid() {
        for (int index = 0; index < DefaultSkins.SKIN_COUNT; index++) {
            NpcSkin skin = NpcSkin.defaultSkin(index);
            org.junit.jupiter.api.Assertions.assertEquals(index, skin.defaultIndex());
            java.util.UUID uuid = DefaultSkins.uuidFor(skin);
            org.junit.jupiter.api.Assertions.assertEquals(index, DefaultSkins.indexOf(uuid));
            org.junit.jupiter.api.Assertions.assertTrue(DefaultSkins.matches(uuid, skin));
        }
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> NpcSkin.defaultSkin(18));
    }
}

package dev.canopii.kdisguises.model;

import dev.canopii.kdisguises.TestTextures;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinTextureTest {

    @Test
    void readsModelAndUrl() {
        SkinTexture slim = SkinTexture.fromProperty(TestTextures.value("abc123", true), "sig");
        assertEquals(SkinModel.SLIM, slim.model());
        assertEquals("http://textures.minecraft.net/texture/abc123", slim.skinUrl().orElseThrow());
        assertEquals("abc123", slim.skinHash().orElseThrow());
        assertTrue(slim.signed());

        SkinTexture classic = SkinTexture.fromProperty(TestTextures.value("def", false), null);
        assertEquals(SkinModel.CLASSIC, classic.model());
        assertFalse(classic.signed());
    }

    @Test
    void toleratesGarbage() {
        SkinTexture texture = SkinTexture.fromProperty("not base64!", "sig");
        assertEquals(SkinModel.CLASSIC, texture.model());
        assertTrue(texture.skinUrl().isEmpty());
    }

    @Test
    void parsesModelNames() {
        assertEquals(SkinModel.SLIM, SkinModel.parse("Alex").orElseThrow());
        assertEquals(SkinModel.CLASSIC, SkinModel.parse("steve").orElseThrow());
        assertTrue(SkinModel.parse("wide-ish").isEmpty());
    }
}

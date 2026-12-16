package dev.canopii.kdisguises.skin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinSourceTest {

    @Test
    void parsesPrefixedSources() throws Exception {
        assertEquals(new SkinSource.PlayerName("Notch"), SkinSource.parse("player:Notch"));
        assertEquals(new SkinSource.Saved("knight"), SkinSource.parse("saved:Knight"));
        assertEquals(new SkinSource.File("cool.png"), SkinSource.parse("file:cool.png"));
        assertInstanceOf(SkinSource.Url.class, SkinSource.parse("url:https://example.com/s.png"));
    }

    @Test
    void parsesBareSources() throws Exception {
        assertEquals(new SkinSource.PlayerName("jeb_"), SkinSource.parse("jeb_"));
        assertInstanceOf(SkinSource.Url.class, SkinSource.parse("https://example.com/skin.png"));
        assertEquals(new SkinSource.File("skin.png"), SkinSource.parse("skin.png"));
    }

    @Test
    void uploadPermissionOnlyForImages() throws Exception {
        assertTrue(SkinSource.parse("https://example.com/a.png").requiresUploadPermission());
        assertTrue(SkinSource.parse("file:a.png").requiresUploadPermission());
        assertFalse(SkinSource.parse("player:Notch").requiresUploadPermission());
        assertFalse(SkinSource.parse("saved:a").requiresUploadPermission());
    }

    @Test
    void rejectsInvalidInput() {
        for (String bad : new String[]{"", "x", "player:has space", "url:ftp://host/a.png", "url:https://",
                "url:https://user:pw@host/a.png", "file:../../secret.png", "file:a/b.png", "file:.hidden.png",
                "file:notpng.txt", "unknown:value", "saved:../x"}) {
            assertThrows(SkinException.class, () -> SkinSource.parse(bad), bad);
        }
    }
}

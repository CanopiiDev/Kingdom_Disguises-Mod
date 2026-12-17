package dev.canopii.kdisguises.command;

import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.skin.SkinSource;
import dev.canopii.kdisguises.util.UserException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParseSourceTest {

    @Test
    void trailingModelTokenIsSplitOff() {
        DisguiseActions.ParsedSource parsed = DisguiseActions.parseSource("https://example.com/skin.png slim");
        assertInstanceOf(SkinSource.Url.class, parsed.source());
        assertEquals(SkinModel.SLIM, parsed.model());
    }

    @Test
    void sourceWithoutModelKeepsNull() {
        DisguiseActions.ParsedSource parsed = DisguiseActions.parseSource("Notch");
        assertInstanceOf(SkinSource.PlayerName.class, parsed.source());
        assertNull(parsed.model());
    }

    @Test
    void singleTokenNamedLikeAModelIsAPlayer() {
        DisguiseActions.ParsedSource parsed = DisguiseActions.parseSource("alex");
        assertInstanceOf(SkinSource.PlayerName.class, parsed.source());
        assertNull(parsed.model());
    }

    @Test
    void invalidSourceBecomesUserError() {
        UserException e = assertThrows(UserException.class, () -> DisguiseActions.parseSource("ftp://example.com/a.png"));
        assertEquals("skin-error.", e.messageKey().substring(0, "skin-error.".length()));
    }
}

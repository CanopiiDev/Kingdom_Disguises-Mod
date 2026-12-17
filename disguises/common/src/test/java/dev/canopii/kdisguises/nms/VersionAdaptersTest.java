package dev.canopii.kdisguises.nms;

import org.junit.jupiter.api.Test;

import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class VersionAdaptersTest {

    @Test
    void matchesSupportedVersions() {
        assertEquals("1.21.4", VersionAdapters.match("1.21.4"));
        assertEquals("26.2", VersionAdapters.match("26.2"));
        assertEquals("26.2", VersionAdapters.match("26.2.1"));
    }

    @Test
    void rejectsOtherVersions() {
        assertNull(VersionAdapters.match("1.21.5"));
        assertNull(VersionAdapters.match("1.21.41"));
        assertNull(VersionAdapters.match("26.20"));
        assertNull(VersionAdapters.match("26.1"));
        assertNull(VersionAdapters.match(null));
    }

    @Test
    void unsupportedVersionFallsBackToApiOnly() {
        assertInstanceOf(ApiOnlyAdapter.class,
                VersionAdapters.load(null, null, "1.20.1", "auto", Logger.getLogger("test")));
        assertInstanceOf(ApiOnlyAdapter.class,
                VersionAdapters.load(null, null, "1.21.4", "api-only", Logger.getLogger("test")));
    }
}

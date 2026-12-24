package dev.canopii.kingdomnpcs.npc;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Picks profile UUIDs that make the client render a specific built-in skin.
 *
 * <p>Both the 1.21.4 and 26.2 clients choose a default skin as
 * {@code DEFAULT_SKINS[Math.floorMod(uuid.hashCode(), 18)]}, where the table holds the nine slim
 * (Alex-model) skins followed by the nine wide (Steve-model) skins in the order alex, ari, efe, kai,
 * makena, noor, steve, sunny, zuri. Steve (wide) is therefore index 15 and Alex (slim) index 0.
 * Verified against the decompiled {@code DefaultPlayerSkin} of both client versions.</p>
 */
public final class DefaultSkins {

    public static final int SKIN_COUNT = 18;
    public static final int STEVE_INDEX = 15;
    public static final int ALEX_INDEX = 0;

    private DefaultSkins() {
    }

    public static int indexOf(UUID uuid) {
        return Math.floorMod(uuid.hashCode(), SKIN_COUNT);
    }

    /** A random version-2 UUID (never a real Mojang account) whose default skin is {@code index}. */
    public static UUID uuidFor(int index) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        while (true) {
            UUID uuid = randomV2(random);
            if (indexOf(uuid) == index) {
                return uuid;
            }
        }
    }

    /** A random version-2 UUID, used for textured NPCs. */
    public static UUID randomUuid() {
        return randomV2(ThreadLocalRandom.current());
    }

    private static UUID randomV2(ThreadLocalRandom random) {
        long most = random.nextLong();
        long least = random.nextLong();
        most = (most & ~0xF000L) | 0x2000L; // version 2
        least = (least & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L; // IETF variant
        return new UUID(most, least);
    }

    public static UUID uuidFor(NpcSkin skin) {
        return switch (skin.type()) {
            case STEVE -> uuidFor(STEVE_INDEX);
            case ALEX -> uuidFor(ALEX_INDEX);
            case DEFAULT -> uuidFor(skin.defaultIndex());
            case TEXTURE -> randomUuid();
        };
    }

    /** True if the UUID already renders the skin's default (no new UUID needed). */
    public static boolean matches(UUID uuid, NpcSkin skin) {
        return switch (skin.type()) {
            case STEVE -> indexOf(uuid) == STEVE_INDEX;
            case ALEX -> indexOf(uuid) == ALEX_INDEX;
            case DEFAULT -> indexOf(uuid) == skin.defaultIndex();
            case TEXTURE -> true;
        };
    }
}

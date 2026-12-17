package dev.canopii.kdisguises.util;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player cooldown for actions that call external APIs.
 */
public final class Cooldowns {

    private final Map<UUID, Long> lastUse = new ConcurrentHashMap<>();

    /**
     * Records a use if the cooldown has passed.
     *
     * @return remaining cooldown, or {@link Duration#ZERO} if the action may proceed (and was recorded)
     */
    public Duration tryUse(UUID player, Duration cooldown) {
        long now = System.currentTimeMillis();
        Long last = lastUse.get(player);
        if (last != null) {
            long remaining = last + cooldown.toMillis() - now;
            if (remaining > 0) {
                return Duration.ofMillis(remaining);
            }
        }
        lastUse.put(player, now);
        return Duration.ZERO;
    }

    public void forget(UUID player) {
        lastUse.remove(player);
    }
}

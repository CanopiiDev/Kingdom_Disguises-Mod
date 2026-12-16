package dev.canopii.kdisguises.nms;

import java.util.UUID;

/**
 * Supplies profile overrides to the packet layer.
 *
 * <p><strong>Called from Netty I/O threads</strong>: implementations must be thread-safe and must
 * not touch the Bukkit API.</p>
 */
@FunctionalInterface
public interface ProfileOverrideProvider {

    /**
     * @param target the player whose profile is being sent
     * @param viewer the player receiving the packet
     * @return the override to apply, or null to send the real profile
     */
    ProfileOverride lookup(UUID target, UUID viewer);
}

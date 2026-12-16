package dev.canopii.kdisguises.nms;

import org.bukkit.entity.Player;

/**
 * Version specific functionality that has no Paper API equivalent.
 *
 * <p>Paper has no API to show a <em>different</em> profile to other players without also
 * changing the server-side profile (which would change {@code Player#getName()} and break
 * name-based plugins). Implementations therefore rewrite outgoing player-info packets per
 * viewer, leaving the server's view of the player untouched.</p>
 */
public interface VersionAdapter {

    /** Short identifier for logs, e.g. "1.21.4". */
    String id();

    /** Whether packet level profile rewriting is available. */
    boolean supportsProfileRewriting();

    /** Installs the packet rewriter on the viewer's connection. Safe to call repeatedly. */
    void inject(Player viewer);

    /** Removes the packet rewriter from the viewer's connection, if present. */
    void uninject(Player viewer);

    /**
     * Makes the player's own client re-read its profile (skin/name) by re-sending its player-info
     * entry and a same-world respawn. Inventory, position, health, effects and abilities are
     * re-synchronised by the server.
     *
     * @return true if the refresh was performed
     */
    boolean refreshSelf(Player player);
}

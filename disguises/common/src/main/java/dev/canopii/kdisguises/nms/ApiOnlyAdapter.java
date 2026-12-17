package dev.canopii.kdisguises.nms;

import org.bukkit.entity.Player;

/**
 * Fallback used on unsupported server versions. Display names, tab-list names and nametags still
 * work through the Paper API, but profile names and skins cannot be changed per viewer.
 */
public final class ApiOnlyAdapter implements VersionAdapter {

    @Override
    public String id() {
        return "api-only";
    }

    @Override
    public boolean supportsProfileRewriting() {
        return false;
    }

    @Override
    public void inject(Player viewer) {
        // no packet access on unsupported versions
    }

    @Override
    public void uninject(Player viewer) {
        // no packet access on unsupported versions
    }

    @Override
    public boolean refreshSelf(Player player) {
        return false;
    }
}

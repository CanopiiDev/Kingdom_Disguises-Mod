package dev.canopii.kdisguises.disguise;

import dev.canopii.kdisguises.nms.ProfileOverride;
import dev.canopii.kdisguises.nms.ProfileOverrideProvider;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe table of profile overrides read by the packet layer on Netty threads.
 */
public final class OverrideRegistry implements ProfileOverrideProvider {

    private final Map<UUID, ProfileOverride> overrides = new ConcurrentHashMap<>();
    private volatile boolean showToSelf;

    public OverrideRegistry(boolean showToSelf) {
        this.showToSelf = showToSelf;
    }

    public void showToSelf(boolean showToSelf) {
        this.showToSelf = showToSelf;
    }

    public boolean showToSelf() {
        return showToSelf;
    }

    public void set(UUID target, ProfileOverride override) {
        if (override == null) {
            overrides.remove(target);
        } else {
            overrides.put(target, override);
        }
    }

    public ProfileOverride get(UUID target) {
        return overrides.get(target);
    }

    public void clear() {
        overrides.clear();
    }

    @Override
    public ProfileOverride lookup(UUID target, UUID viewer) {
        ProfileOverride override = overrides.get(target);
        if (override == null || (!showToSelf && target.equals(viewer))) {
            return null;
        }
        return override;
    }
}

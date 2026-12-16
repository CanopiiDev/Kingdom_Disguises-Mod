package dev.canopii.kdisguises.skin;

import java.util.Locale;

/**
 * A failure while resolving a skin. The {@link Reason} maps to a user facing message.
 */
public final class SkinException extends Exception {

    public enum Reason {
        INVALID_SOURCE,
        PLAYER_NOT_FOUND,
        NO_SKIN,
        FILE_NOT_FOUND,
        SAVED_SKIN_NOT_FOUND,
        INVALID_IMAGE,
        TOO_LARGE,
        BAD_DIMENSIONS,
        BLOCKED_ADDRESS,
        HTTP_ERROR,
        RATE_LIMITED,
        NETWORK,
        SIGNING_FAILED;

        /** Message key in messages.yml. */
        public String messageKey() {
            return "skin-error." + name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    private final Reason reason;
    private final String detail;

    public SkinException(Reason reason, String detail) {
        super(reason + ": " + detail);
        this.reason = reason;
        this.detail = detail == null ? "" : detail;
    }

    public SkinException(Reason reason, String detail, Throwable cause) {
        super(reason + ": " + detail, cause);
        this.reason = reason;
        this.detail = detail == null ? "" : detail;
    }

    public Reason reason() {
        return reason;
    }

    public String detail() {
        return detail;
    }
}

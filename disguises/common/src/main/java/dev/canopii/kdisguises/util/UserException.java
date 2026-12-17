package dev.canopii.kdisguises.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A failure caused by user input; carries a messages.yml key and plain-text placeholders.
 */
public final class UserException extends RuntimeException {

    private final String messageKey;
    private final Map<String, String> placeholders;

    public UserException(String messageKey) {
        this(messageKey, Map.of());
    }

    public UserException(String messageKey, String placeholder, Object value) {
        this(messageKey, Map.of(placeholder, String.valueOf(value)));
    }

    public UserException(String messageKey, Map<String, String> placeholders) {
        super(messageKey, null, false, false);
        this.messageKey = messageKey;
        this.placeholders = new LinkedHashMap<>(placeholders);
    }

    public String messageKey() {
        return messageKey;
    }

    public Map<String, String> placeholders() {
        return placeholders;
    }
}

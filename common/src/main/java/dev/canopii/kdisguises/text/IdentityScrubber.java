package dev.canopii.kdisguises.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Replaces real player names with disguise names inside server generated messages (join, quit,
 * death and advancement messages). Handles plain text, translation arguments, shift-click
 * insertions and entity hover tooltips, all of which vanilla fills with the real name.
 */
public final class IdentityScrubber {

    private IdentityScrubber() {
    }

    /**
     * @param component    the message
     * @param replacements real name to disguise name
     */
    public static Component scrub(Component component, Map<String, String> replacements) {
        if (component == null || replacements.isEmpty()) {
            return component;
        }
        Component result = component;
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            result = scrubOne(result, entry.getKey(), entry.getValue());
        }
        return result;
    }

    private static Component scrubOne(Component component, String real, String fake) {
        Pattern word = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(real) + "(?![A-Za-z0-9_])");
        Component replaced = component.replaceText(TextReplacementConfig.builder()
                .match(word)
                .replacement(fake)
                .build());
        return scrubStructure(replaced, word, fake);
    }

    private static Component scrubStructure(Component component, Pattern word, String fake) {
        Component result = component;
        Style style = result.style();
        String insertion = style.insertion();
        if (insertion != null && word.matcher(insertion).find()) {
            result = result.insertion(word.matcher(insertion).replaceAll(fake));
        }
        HoverEvent<?> hover = style.hoverEvent();
        if (hover != null) {
            result = result.hoverEvent(scrubHover(hover, word, fake));
        }
        if (result instanceof TranslatableComponent translatable && !translatable.arguments().isEmpty()) {
            List<Component> args = new ArrayList<>();
            for (var argument : translatable.arguments()) {
                args.add(scrubOneDeep(argument.asComponent(), word, fake));
            }
            result = translatable.arguments(args);
        }
        if (!result.children().isEmpty()) {
            List<Component> children = new ArrayList<>(result.children().size());
            for (Component child : result.children()) {
                children.add(scrubStructure(child, word, fake));
            }
            result = result.children(children);
        }
        return result;
    }

    private static Component scrubOneDeep(Component component, Pattern word, String fake) {
        Component replaced = component.replaceText(TextReplacementConfig.builder().match(word).replacement(fake).build());
        return scrubStructure(replaced, word, fake);
    }

    @SuppressWarnings("unchecked")
    private static HoverEvent<?> scrubHover(HoverEvent<?> hover, Pattern word, String fake) {
        Object value = hover.value();
        if (value instanceof HoverEvent.ShowEntity entity && entity.name() != null) {
            return HoverEvent.showEntity(entity.name(scrubOneDeep(entity.name(), word, fake)));
        }
        if (value instanceof Component text) {
            return HoverEvent.showText(scrubOneDeep(text, word, fake));
        }
        return hover;
    }

    /** Plain text replacement used for tab completions and similar strings. */
    public static String scrubPlain(String input, Map<String, String> replacements) {
        String result = input;
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            if (result.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return result;
    }
}

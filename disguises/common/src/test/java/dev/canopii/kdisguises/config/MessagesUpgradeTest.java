package dev.canopii.kdisguises.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagesUpgradeTest {

    private static YamlConfiguration bundled(String name) throws Exception {
        try (InputStream in = MessagesUpgradeTest.class.getResourceAsStream("/disguises/" + name)) {
            assertNotNull(in, name + " is bundled");
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @Test
    void previousDefaultsDifferFromTheCurrentOnes() throws Exception {
        YamlConfiguration defaults = bundled("messages.yml");
        YamlConfiguration previous = bundled("messages-previous.yml");
        for (String key : previous.getKeys(true)) {
            if (previous.isConfigurationSection(key)) continue;
            Object current = defaults.get(key, null);
            assertNotNull(current, key + " still exists");
            for (Object former : previous.getList(key, List.of())) {
                assertNotEquals(current, former, key + " lists the current default as a former one");
            }
        }
    }

    @Test
    void replacesUneditedMessagesAndKeepsEditedOnes() throws Exception {
        YamlConfiguration defaults = bundled("messages.yml");
        YamlConfiguration previous = bundled("messages-previous.yml");

        YamlConfiguration file = new YamlConfiguration();
        file.set("list.entry", previous.getList("list.entry").get(0));               // untouched old default
        file.set("preset.info", previous.getList("preset.info").get(0));             // untouched old list
        file.set("help", List.of("<yellow>Our own help"));                          // edited by the server
        file.set("preset.edit-unknown-field", "<red>Eigen tekst");                    // edited by the server
        file.setDefaults(defaults);

        List<String> upgraded = Messages.upgrade(file, defaults, previous);

        assertEquals(List.of("preset.info", "list.entry"), upgraded);
        assertEquals(defaults.getString("list.entry"), file.getString("list.entry"));
        assertTrue(file.getString("list.entry").contains("<mob>"));
        assertTrue(file.getStringList("preset.info").contains("<gray>Mob: <white><mob>"));
        assertEquals(List.of("<yellow>Our own help"), file.getStringList("help"));
        assertEquals("<red>Eigen tekst", file.getString("preset.edit-unknown-field"));
    }

    @Test
    void leavesFilesWithoutTheKeysAlone() throws Exception {
        YamlConfiguration defaults = bundled("messages.yml");
        YamlConfiguration file = new YamlConfiguration();
        file.setDefaults(defaults);
        assertTrue(Messages.upgrade(file, defaults, bundled("messages-previous.yml")).isEmpty());
        assertFalse(file.contains("list.entry", true), "missing keys are not written into the file");
    }
}

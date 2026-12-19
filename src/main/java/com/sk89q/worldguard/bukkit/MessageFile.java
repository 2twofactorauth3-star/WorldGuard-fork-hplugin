package com.sk89q.worldguard.bukkit;

import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldguard.bukkit.BukkitMessages.MessageDefinition;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

final class MessageFile {
    private MessageFile() {
    }

    static Map<String, MessageDefinition> load(WorldGuardPlugin plugin, int actionBarMultipleLinesMode) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        plugin.createDefaultConfiguration(file, "messages.yml");
        YAMLProcessor config = new CommentedYamlProcessor(
                file, () -> plugin.getDefaultConfigurationResource("messages.yml"), plugin.getLogger());
        try {
            BukkitConfigValidator.validateNoDuplicateKeys(plugin, file);
            config.load();
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "@wglog:unableLoadMessages@", e);
            return Map.of();
        }
        BukkitConfigValidator.validateMessages(plugin, config, file, actionBarMultipleLinesMode);

        Map<String, MessageDefinition> definitions = new LinkedHashMap<>(MessageDefinitions.bundled(plugin));
        definitions.putAll(MessageDefinitions.readDefinitions(config.getProperty("messages")));
        return definitions;
    }
}

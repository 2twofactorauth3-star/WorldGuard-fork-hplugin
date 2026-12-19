package com.sk89q.worldguard.bukkit;

import com.sk89q.util.yaml.YAMLProcessor;
import org.bukkit.entity.Player;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

import static com.sk89q.worldguard.bukkit.BukkitMessages.*;

final class MessageDefinitions {
    private MessageDefinitions() {
    }

    static Map<String, MessageDefinition> bundled(WorldGuardPlugin plugin) {
        try (InputStream input = plugin.getDefaultConfigurationResource("messages.yml")) {
            if (input == null) return Map.of();
            Object rootValue = new Yaml().load(input);
            if (!(rootValue instanceof Map<?, ?> root)) return Map.of();
            Object messagesValue = root.get("messages");
            if (!(messagesValue instanceof Map<?, ?> messages)) return Map.of();

            return readDefinitions(messages);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "@wglog:unableReadBundledMessages@", e);
            return Map.of();
        }
    }

    static List<String> readLines(Object value) {
        if (value instanceof String string) {
            return string.isEmpty() ? List.of() : List.of(string);
        }
        if (!(value instanceof Collection<?> collection)) {
            return List.of();
        }

        List<String> lines = new ArrayList<>(collection.size());
        for (Object line : collection) {
            if (line instanceof String string && !string.isEmpty()) {
                lines.add(string);
            }
        }
        return List.copyOf(lines);
    }

    static List<String> readTitleLines(Object value) {
        if (value instanceof String string) {
            return string.isEmpty() ? List.of() : List.of(string);
        }
        if (!(value instanceof Collection<?> collection)) {
            return List.of();
        }

        List<String> lines = new ArrayList<>(2);
        for (Object line : collection) {
            if (lines.size() == 2) break;
            lines.add(line instanceof String string ? string : "");
        }
        if (MessageDelivery.allEmpty(lines)) return List.of();
        return List.copyOf(lines);
    }

    static Map<String, List<String>> readMessages(YAMLProcessor config) {
        Map<String, List<String>> messages = new LinkedHashMap<>();
        for (Map.Entry<String, MessageDefinition> entry
                : readDefinitions(config.getProperty("messages")).entrySet()) {
            messages.put(entry.getKey(), entry.getValue().messages);
        }
        return Map.copyOf(messages);
    }

    static Map<String, MessageDefinition> readDefinitions(Object value) {
        Map<String, MessageDefinition> definitions = new LinkedHashMap<>();
        collectDefinitions(value, "", definitions);
        return Map.copyOf(definitions);
    }

    private static void collectDefinitions(
            Object value, String key, Map<String, MessageDefinition> definitions) {
        Map<?, ?> map;
        if (value instanceof com.sk89q.util.yaml.YAMLNode node) {
            map = node.getMap();
        } else if (value instanceof Map<?, ?> valueMap) {
            map = valueMap;
        } else {
            return;
        }

        if (!key.isEmpty() && (map.containsKey("message")
                || map.containsKey("mode") || map.containsKey("cooldownMillis"))) {
            DeliveryMode mode = DeliveryMode.parse(map.get("mode"));
            Object messageValue = map.get("message");
            List<String> messages = mode == DeliveryMode.TITLE
                    ? readTitleLines(messageValue)
                    : readLines(messageValue);
            long cooldownMillis = readCooldown(map.get("cooldownMillis"));
            definitions.put(key, new MessageDefinition(messages, mode, cooldownMillis, WorldFilter.read(map.get("worlds"))));
            return;
        }

        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String child) || child.isEmpty()) {
                continue;
            }
            String childKey = key.isEmpty()
                    ? child
                    : key + Character.toUpperCase(child.charAt(0)) + child.substring(1);
            collectDefinitions(entry.getValue(), childKey, definitions);
        }
    }

    static long readCooldown(Object value) {
        try {
            long millis = parseCooldown(value);
            return millis == -1 ? -1 : Math.clamp(millis, 1000, 60000);
        } catch (IllegalArgumentException ignored) {
            return -1;
        }
    }

    static boolean isValidCooldown(Object value) {
        try {
            return parseCooldown(value) == readCooldown(value);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static long parseCooldown(Object value) {
        if (value == null) return -1;
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String string) return Long.parseLong(string);
        throw new IllegalArgumentException();
    }

    enum DeliveryMode {
        MESSAGE,
        ACTION_BAR,
        TITLE;

        static DeliveryMode parse(Object value) {
            if (!(value instanceof String string)) return MESSAGE;
            return switch (string.toLowerCase(java.util.Locale.ROOT)) {
                case "actionbar" -> ACTION_BAR;
                case "title" -> TITLE;
                default -> MESSAGE;
            };
        }
    }

    static final class WorldFilter {
        static final WorldFilter ALL = new WorldFilter(false, Set.of());

        public final boolean whitelist;
        public final Set<String> names;
        public final boolean allWorlds;

        private WorldFilter(boolean whitelist, Set<String> names) {
            this.whitelist = whitelist;
            this.names = names;
            this.allWorlds = names.contains("*");
        }

        static WorldFilter read(Object value) {
            Map<?, ?> map;
            if (value instanceof com.sk89q.util.yaml.YAMLNode node) {
                map = node.getMap();
            } else if (value instanceof Map<?, ?> values) {
                map = values;
            } else {
                return ALL;
            }
            if (!(map.get("type") instanceof String type)) return ALL;
            if (!type.equalsIgnoreCase("blacklist") && !type.equalsIgnoreCase("whitelist")) return ALL;
            Set<String> names = Set.copyOf(readLines(map.get("list")));
            return new WorldFilter(type.equalsIgnoreCase("whitelist"), names);
        }

        boolean allows(Player player) {
            if (this == ALL || player == null) return true;
            boolean matches = allWorlds || names.contains(player.getWorld().getName());
            return whitelist == matches;
        }
    }

}

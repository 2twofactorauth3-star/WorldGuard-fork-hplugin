/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldguard.bukkit;

import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldguard.bukkit.util.MMSupport;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads and applies all configurable player-facing messages.
 */
public final class BukkitMessages {

    private static final Pattern PLACEHOLDER_MARKER =
            Pattern.compile("@wgarg:([A-Za-z][A-Za-z0-9]*):([A-Za-z0-9_-]*)(?::(component))?@");
    private static final Pattern MESSAGE_TOKEN = Pattern.compile("@wg:([A-Za-z0-9]+)@");
    private static final Base64.Encoder PLACEHOLDER_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final int TITLE_DELIVERY = 1;
    private static final int ACTION_BAR_DELIVERY = 2;

    private final WorldGuardPlugin plugin;
    private final File file;
    private final Map<Player, Map<String, Long>> cooldowns = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile Map<String, Replacement> replacements = Map.of();
    private volatile String prefix = "";
    private volatile int actionBarMultipleLinesMode = 2;

    public BukkitMessages(WorldGuardPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "messages.yml");
    }

    BukkitMessages(Map<String, List<String>> messages, String prefix) {
        this.plugin = null;
        this.file = null;
        this.prefix = prefix;
        Map<String, Replacement> loaded = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : messages.entrySet()) {
            MessageDefinition definition =
                    new MessageDefinition(entry.getValue(), DeliveryMode.MESSAGE, -1, WorldFilter.ALL);
            loaded.put(entry.getKey(), new Replacement(entry.getKey(), definition));
        }
        replacements = Map.copyOf(loaded);
    }

    public void load() {
        plugin.createDefaultConfiguration(file, "messages.yml");
        prefix = plugin.getLocaleManager().configuredPrefix();
        actionBarMultipleLinesMode = plugin.getLocaleManager().configuredActionBarMultipleLinesMode();
        migrateBooleanLikeKeys();

        YAMLProcessor config = new CommentedYamlProcessor(
                file, () -> plugin.getDefaultConfigurationResource("messages.yml"), plugin.getLogger());
        try {
            BukkitConfigValidator.validateNoDuplicateKeys(plugin, file);
            config.load();
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "@wglog:unableLoadMessages@", e);
            replacements = Map.of();
            return;
        }
        Set<String> bundledKeys = loadBundledKeys(config);
        BukkitConfigValidator.validateMessages(plugin, config, file, actionBarMultipleLinesMode);

        Map<String, MessageDefinition> configuredMessages = readDefinitions(config.getProperty("messages"));
        Map<String, Replacement> loaded = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>(bundledKeys);
        keys.addAll(configuredMessages.keySet());
        for (String key : keys) {
            MessageDefinition definition = configuredMessages.getOrDefault(key, MessageDefinition.EMPTY);
            loaded.put(key, new Replacement(key, definition));
        }
        replacements = Map.copyOf(loaded);
        cooldowns.clear();
    }

    private Set<String> loadBundledKeys(YAMLProcessor config) {
        try (InputStream input = plugin.getDefaultConfigurationResource("messages.yml")) {
            if (input == null) return Set.of();
            Object rootValue = new Yaml().load(input);
            if (!(rootValue instanceof Map<?, ?> root)) return Set.of();
            Object messagesValue = root.get("messages");
            if (!(messagesValue instanceof Map<?, ?> messages)) return Set.of();

            if (mergeMissingMessages(config, messages)) config.save();
            return readDefinitions(messages).keySet();
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "@wglog:unableReadBundledMessages@", e);
            return Set.of();
        }
    }

    static boolean mergeMissingMessages(YAMLProcessor config, Map<?, ?> defaults) {
        Set<String> configured = readDefinitions(config.getProperty("messages")).keySet();
        return mergeMissingMessages(config, defaults, "messages", "", configured);
    }

    private static boolean mergeMissingMessages(
            YAMLProcessor config, Map<?, ?> defaults, String path, String key, Set<String> configured) {
        if (!key.isEmpty() && (defaults.containsKey("message")
                || defaults.containsKey("mode") || defaults.containsKey("cooldownMillis"))) {
            if (configured.contains(key)) return false;
            config.setProperty(path, defaults);
            return true;
        }
        boolean changed = false;
        for (Map.Entry<?, ?> entry : defaults.entrySet()) {
            if (!(entry.getKey() instanceof String child) || child.isEmpty()
                    || !(entry.getValue() instanceof Map<?, ?> section)) continue;
            String childKey = key.isEmpty() ? child
                    : key + Character.toUpperCase(child.charAt(0)) + child.substring(1);
            changed |= mergeMissingMessages(config, section, path + "." + child, childKey, configured);
        }
        return changed;
    }

    private static String token(String key) {
        return "@wg:" + key + "@";
    }

    private void migrateBooleanLikeKeys() {
        try {
            String contents = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            String migrated = contents.replaceAll("(?m)^ {2}(yes|no):\\r?$", "  '$1':");
            if (!contents.equals(migrated)) {
                Files.writeString(file.toPath(), migrated, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "@wglog:unableMigrateBooleanKeys@", e);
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
        if (allEmpty(lines)) return List.of();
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

    private static Map<String, MessageDefinition> readDefinitions(Object value) {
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

    public List<String> lines(String input) {
        return render(input, false);
    }

    private List<String> render(String input, boolean preserveEmptyLines) {
        return render(input, preserveEmptyLines, null);
    }

    private List<String> render(String input, boolean preserveEmptyLines, Player recipient) {
        if (input == null || input.isEmpty()) return List.of();
        if (!input.contains("@wg:")) {
            String value = replacePlaceholder(input, "prefix", prefix);
            return preserveEmptyLines || !value.isEmpty() ? List.of(value) : List.of();
        }

        List<String> rendered = List.of(input);
        for (int pass = 0; pass < 16; pass++) {
            List<String> previous = rendered;
            if (previous.size() == 1) {
                rendered = expandSource(previous.get(0), recipient);
            } else {
                List<String> next = new ArrayList<>(previous.size());
                for (String source : previous) next.addAll(expandSource(source, recipient));
                rendered = List.copyOf(next);
            }
            if (rendered.isEmpty() || rendered.equals(previous)) break;
        }
        List<String> formatted = new ArrayList<>(rendered.size());
        for (String line : rendered) {
            String value = replacePlaceholder(line, "prefix", prefix);
            if (preserveEmptyLines || !value.isEmpty()) formatted.add(value);
        }
        return List.copyOf(formatted);
    }

    private List<String> expandSource(String source, Player recipient) {
        if (!source.contains("@wg:")) return List.of(source);
        Map<String, Replacement> available = replacements;
        Matcher matcher = MESSAGE_TOKEN.matcher(source);
        List<String> direct = directReplacement(matcher, available, recipient);
        if (direct != null) return direct;
        matcher.reset();
        Matcher argumentMatcher = null;
        List<StringBuilder> outputs = new ArrayList<>();
        outputs.add(new StringBuilder(source.length()));
        int cursor = 0;
        boolean changed = false;
        while (matcher.find()) {
            String literal = source.substring(cursor, matcher.start());
            for (StringBuilder output : outputs) output.append(literal);

            int argumentEnd = matcher.end();
            Map<String, String> placeholders = Map.of();
            if (source.startsWith("@wgarg:", argumentEnd)) {
                placeholders = new LinkedHashMap<>();
                if (argumentMatcher == null) argumentMatcher = PLACEHOLDER_MARKER.matcher(source);
                argumentMatcher.region(argumentEnd, source.length());
                while (argumentMatcher.lookingAt()) {
                    String value = argumentMatcher.group(3) == null
                            ? MMSupport.escape(decodePlaceholder(argumentMatcher.group(2)))
                            : MMSupport.componentTag(argumentMatcher.group(2));
                    placeholders.put(argumentMatcher.group(1), value);
                    argumentEnd = argumentMatcher.end();
                    argumentMatcher.region(argumentEnd, source.length());
                }
            }

            Replacement replacement = available.get(matcher.group(1));
            if (replacement == null) {
                for (StringBuilder output : outputs) output.append(matcher.group());
            } else {
                if (!replacement.worlds.allows(recipient)) return List.of();
                changed = true;
                List<String> choices = replacement.messages.isEmpty() ? List.of("") : replacement.messages;
                outputs = expandChoices(outputs, choices, placeholders);
            }
            cursor = argumentEnd;
            matcher.region(cursor, source.length());
        }
        if (!changed) return List.of(source);
        String tail = source.substring(cursor);
        List<String> expanded = new ArrayList<>(outputs.size());
        for (StringBuilder output : outputs) {
            String value = output.append(tail).toString();
            expanded.add(value);
        }
        return List.copyOf(expanded);
    }

    private static List<String> directReplacement(
            Matcher matcher, Map<String, Replacement> available, Player recipient) {
        if (!matcher.matches()) return null;
        Replacement replacement = available.get(matcher.group(1));
        if (replacement == null) return null;
        if (!replacement.worlds.allows(recipient)) return List.of();
        return replacement.messages.isEmpty() ? List.of("") : replacement.messages;
    }

    private static List<StringBuilder> expandChoices(
            List<StringBuilder> outputs, List<String> choices, Map<String, String> placeholders) {
        if (choices.size() == 1) {
            String value = replacePlaceholders(choices.get(0), placeholders);
            for (StringBuilder output : outputs) output.append(value);
            return outputs;
        }
        List<StringBuilder> expanded = new ArrayList<>(outputs.size() * choices.size());
        for (StringBuilder output : outputs) {
            for (String choice : choices) {
                expanded.add(new StringBuilder(output).append(replacePlaceholders(choice, placeholders)));
            }
        }
        return expanded;
    }

    private static String replacePlaceholders(String text, Map<String, String> placeholders) {
        for (Map.Entry<String, String> placeholder : placeholders.entrySet()) {
            text = replacePlaceholder(text, placeholder.getKey(), placeholder.getValue());
        }
        return text;
    }

    public static String template(String key, Object... placeholders) {
        if (key == null || key.isEmpty()) return "";
        if ((placeholders.length & 1) != 0) {
            throw new IllegalArgumentException("Placeholders must be provided as key/value pairs");
        }
        StringBuilder output = new StringBuilder(token(key));
        for (int i = 0; i < placeholders.length; i += 2) {
            String name = String.valueOf(placeholders[i]);
            if (!isPlaceholderName(name)) {
                throw new IllegalArgumentException("Invalid placeholder name: " + name);
            }
            Object value = placeholders[i + 1];
            output.append("@wgarg:").append(name).append(':');
            if (value instanceof Component component) {
                output.append(MMSupport.encodeComponent(component)).append(":component");
            } else {
                output.append(PLACEHOLDER_ENCODER.encodeToString(String.valueOf(value).getBytes(StandardCharsets.UTF_8)));
            }
            output.append('@');
        }
        return output.toString();
    }

    private static boolean isPlaceholderName(String name) {
        if (name.isEmpty() || !isAsciiLetter(name.charAt(0))) return false;
        for (int index = 1; index < name.length(); index++) {
            char character = name.charAt(index);
            if (!isAsciiLetter(character) && (character < '0' || character > '9')) return false;
        }
        return true;
    }

    private static boolean isAsciiLetter(char character) {
        return character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z';
    }

    public static String replacePlaceholder(String input, String name, Object value) {
        if (input == null || input.isEmpty() || name == null || name.isEmpty()) return input;
        if (input.indexOf('{') < 0 && input.indexOf('%') < 0) return input;
        String braced = "{" + name + "}";
        String percent = "%" + name + "%";
        String replacement = value == null ? "" : String.valueOf(value);
        StringBuilder output = null;
        int cursor = 0;
        while (cursor < input.length()) {
            int bracedIndex = input.indexOf(braced, cursor);
            int percentIndex = input.indexOf(percent, cursor);
            int nextIndex;
            String token;
            if (bracedIndex < 0 || percentIndex >= 0 && percentIndex < bracedIndex) {
                nextIndex = percentIndex;
                token = percent;
            } else {
                nextIndex = bracedIndex;
                token = braced;
            }
            if (nextIndex < 0) break;
            if (output == null) output = new StringBuilder(input.length() + replacement.length());
            output.append(input, cursor, nextIndex).append(replacement);
            cursor = nextIndex + token.length();
        }
        if (output == null) return input;
        return output.append(input, cursor, input.length()).toString();
    }

    public Component component(String input) {
        return componentFor(null, input);
    }

    public Component componentFor(CommandSender sender, String input) {
        if (input == null || !input.contains("@wg:") && !input.contains("{prefix}")) return MMSupport.componentFor(sender, input);
        List<String> translated = render(input, false, sender instanceof Player player ? player : null);
        return translated.isEmpty() ? MMSupport.component("") : MMSupport.componentFor(sender, translated.get(0));
    }

    public Component component(String input, TagResolver resolver) {
        return componentFor(null, input, resolver);
    }

    public Component componentFor(CommandSender sender, String input, TagResolver resolver) {
        if (input == null || !input.contains("@wg:") && !input.contains("{prefix}")) {
            return MMSupport.componentFor(sender, input, resolver);
        }
        List<String> translated = render(input, false, sender instanceof Player player ? player : null);
        return MMSupport.componentFor(sender, translated.isEmpty() ? "" : translated.get(0), resolver);
    }

    public boolean containsPlaceholder(String input) {
        for (String line : lines(input)) {
            if (MMSupport.containsPlaceholder(line)) return true;
        }
        return false;
    }

    public void send(CommandSender sender, String message) {
        if (sender == null || message == null || message.isEmpty()) return;
        List<Replacement> deliveries = findDeliveries(message);
        int deliveryModes = deliveryModes(deliveries);
        boolean title = (deliveryModes & TITLE_DELIVERY) != 0;
        boolean actionBar = (deliveryModes & ACTION_BAR_DELIVERY) != 0;
        List<String> lines = render(message, title, sender instanceof Player player ? player : null);
        if (lines.isEmpty() || allEmpty(lines)) return;
        String actionBarLine = actionBar
                ? selectActionBarLine(lines, actionBarMultipleLinesMode)
                : null;
        if (actionBar && actionBarLine == null) return;
        if (sender instanceof Player player && isCoolingDown(player, deliveries)) return;

        if (title) {
            sendTitle(sender, lines);
            return;
        }
        if (actionBar) {
            sendActionBar(sender, actionBarLine);
            return;
        }
        MMSupport.send(sender, lines);
    }

    private static int deliveryModes(List<Replacement> deliveries) {
        int modes = 0;
        for (Replacement delivery : deliveries) {
            if (delivery.mode == DeliveryMode.TITLE) modes |= TITLE_DELIVERY;
            if (delivery.mode == DeliveryMode.ACTION_BAR) modes |= ACTION_BAR_DELIVERY;
            if (modes == (TITLE_DELIVERY | ACTION_BAR_DELIVERY)) break;
        }
        return modes;
    }

    private static void sendTitle(CommandSender sender, List<String> lines) {
        if (!(sender instanceof Player player)) return;
        Component titleLine = MMSupport.componentFor(player, lines.get(0));
        Component subtitleLine = lines.size() > 1
                ? MMSupport.componentFor(player, lines.get(1))
                : MMSupport.component("");
        player.showTitle(Title.title(titleLine, subtitleLine));
    }

    private static void sendActionBar(CommandSender sender, String line) {
        if (sender instanceof Player player) {
            player.sendActionBar(MMSupport.componentFor(player, line));
        } else {
            MMSupport.send(sender, List.of(line));
        }
    }

    static String selectActionBarLine(List<String> lines, int mode) {
        if (lines == null || lines.isEmpty()) return null;
        if (lines.size() == 1) return lines.get(0);
        if (mode == 1) return null;
        return lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
    }

    public void send(CommandSender sender, com.sk89q.worldedit.util.formatting.text.Component component) {
        if (component == null) return;
        send(sender, toMiniMessage(component));
    }

    static String toMiniMessage(com.sk89q.worldedit.util.formatting.text.Component component) {
        return MMSupport.miniMessage(component);
    }

    private static String decodePlaceholder(String encoded) {
        try {
            return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return "";
        }
    }

    private List<Replacement> findDeliveries(String input) {
        if (!input.contains("@wg:")) return List.of();
        Map<String, Replacement> available = replacements;
        Replacement first = null;
        List<Replacement> found = null;
        Matcher matcher = MESSAGE_TOKEN.matcher(input);
        while (matcher.find()) {
            Replacement replacement = available.get(matcher.group(1));
            if (replacement == null || replacement == first) continue;
            if (first == null) {
                first = replacement;
            } else {
                if (found == null) {
                    found = new ArrayList<>();
                    found.add(first);
                }
                if (!found.contains(replacement)) found.add(replacement);
            }
        }
        return found != null ? List.copyOf(found) : first == null ? List.of() : List.of(first);
    }

    private boolean isCoolingDown(Player player, List<Replacement> deliveries) {
        boolean hasCooldown = false;
        for (Replacement delivery : deliveries) {
            if (delivery.cooldownMillis > 0) {
                hasCooldown = true;
                break;
            }
        }
        if (!hasCooldown) return false;
        long now = System.nanoTime();
        synchronized (cooldowns) {
            Map<String, Long> playerCooldowns = cooldowns.computeIfAbsent(player, ignored -> new LinkedHashMap<>());
            for (Replacement delivery : deliveries) {
                if (delivery.cooldownMillis <= 0) continue;
                Long previous = playerCooldowns.get(delivery.key);
                long cooldownNanos = TimeUnit.MILLISECONDS.toNanos(delivery.cooldownMillis);
                if (previous != null && now - previous < cooldownNanos) return true;
            }
            for (Replacement delivery : deliveries) {
                if (delivery.cooldownMillis > 0) playerCooldowns.put(delivery.key, now);
            }
            return false;
        }
    }

    private static boolean allEmpty(List<String> lines) {
        for (String line : lines) {
            if (!line.isEmpty()) return false;
        }
        return true;
    }

    private enum DeliveryMode {
        MESSAGE,
        ACTION_BAR,
        TITLE;

        private static DeliveryMode parse(Object value) {
            if (!(value instanceof String string)) return MESSAGE;
            return switch (string.toLowerCase(java.util.Locale.ROOT)) {
                case "actionbar" -> ACTION_BAR;
                case "title" -> TITLE;
                default -> MESSAGE;
            };
        }
    }

    private static final class MessageDefinition {
        private static final MessageDefinition EMPTY = new MessageDefinition(List.of(), DeliveryMode.MESSAGE, -1, WorldFilter.ALL);

        public final List<String> messages;
        public final DeliveryMode mode;
        public final long cooldownMillis;
        public final WorldFilter worlds;

        private MessageDefinition(List<String> messages, DeliveryMode mode, long cooldownMillis, WorldFilter worlds) {
            this.messages = messages;
            this.mode = mode;
            this.cooldownMillis = cooldownMillis;
            this.worlds = worlds;
        }
    }

    private static final class Replacement {
        public final String key;
        public final List<String> messages;
        public final DeliveryMode mode;
        public final long cooldownMillis;
        public final WorldFilter worlds;

        private Replacement(String key, MessageDefinition definition) {
            this.key = key;
            this.messages = definition.messages;
            this.mode = definition.mode;
            this.cooldownMillis = definition.cooldownMillis;
            this.worlds = definition.worlds;
        }

    }

    private static final class WorldFilter {
        private static final WorldFilter ALL = new WorldFilter(false, Set.of());

        public final boolean whitelist;
        public final Set<String> names;
        public final boolean allWorlds;

        private WorldFilter(boolean whitelist, Set<String> names) {
            this.whitelist = whitelist;
            this.names = names;
            this.allWorlds = names.contains("*");
        }

        private static WorldFilter read(Object value) {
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

        private boolean allows(Player player) {
            if (this == ALL || player == null) return true;
            boolean matches = allWorlds || names.contains(player.getWorld().getName());
            return whitelist == matches;
        }
    }

}

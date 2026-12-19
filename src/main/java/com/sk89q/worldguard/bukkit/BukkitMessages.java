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
import com.sk89q.worldguard.bukkit.MessageDefinitions.DeliveryMode;
import com.sk89q.worldguard.bukkit.MessageDefinitions.WorldFilter;
import com.sk89q.worldguard.bukkit.util.MMSupport;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Loads and applies all configurable player-facing messages.
 */
public final class BukkitMessages {

    private final WorldGuardPlugin plugin;
    private final Map<Player, Map<String, Long>> cooldowns = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile Map<String, Replacement> replacements = Map.of();
    private volatile String prefix = "";
    private volatile int actionBarMultipleLinesMode = 2;

    public BukkitMessages(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    BukkitMessages(Map<String, List<String>> messages, String prefix) {
        this.plugin = null;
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
        prefix = plugin.getLocaleManager().configuredPrefix();
        actionBarMultipleLinesMode = plugin.getLocaleManager().configuredActionBarMultipleLinesMode();
        Map<String, MessageDefinition> definitions = MessageFile.load(plugin, actionBarMultipleLinesMode);
        Map<String, Replacement> loaded = new LinkedHashMap<>();
        definitions.forEach((key, definition) -> loaded.put(key, new Replacement(key, definition)));
        replacements = Map.copyOf(loaded);
        cooldowns.clear();
    }

    private static Map<String, MessageDefinition> readDefinitions(Object value) {
        return MessageDefinitions.readDefinitions(value);
    }

    static Map<String, List<String>> readMessages(YAMLProcessor config) {
        return MessageDefinitions.readMessages(config);
    }

    static List<String> readLines(Object value) {
        return MessageDefinitions.readLines(value);
    }

    static List<String> readTitleLines(Object value) {
        return MessageDefinitions.readTitleLines(value);
    }

    static long readCooldown(Object value) {
        return MessageDefinitions.readCooldown(value);
    }

    static boolean isValidCooldown(Object value) {
        return MessageDefinitions.isValidCooldown(value);
    }

    public List<String> lines(String input) {
        return render(input, false, null);
    }

    List<String> render(String input, boolean preserveEmptyLines, Player recipient) {
        return MessageRenderer.render(input, preserveEmptyLines, recipient, replacements, prefix);
    }

    public static String template(String key, Object... placeholders) {
        return MessageTemplate.template(key, placeholders);
    }

    public static String replacePlaceholder(String input, String name, Object value) {
        return MessageTemplate.replacePlaceholder(input, name, value);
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
        MessageDelivery.send(this, sender, message, replacements, cooldowns, actionBarMultipleLinesMode);
    }

    static String selectActionBarLine(List<String> lines, int mode) {
        return MessageDelivery.selectActionBarLine(lines, mode);
    }

    public void send(CommandSender sender, com.sk89q.worldedit.util.formatting.text.Component component) {
        if (component == null) return;
        send(sender, toMiniMessage(component));
    }

    static String toMiniMessage(com.sk89q.worldedit.util.formatting.text.Component component) {
        return MMSupport.miniMessage(component);
    }

    static final class MessageDefinition {
        public final List<String> messages;
        public final DeliveryMode mode;
        public final long cooldownMillis;
        public final WorldFilter worlds;

        MessageDefinition(List<String> messages, DeliveryMode mode, long cooldownMillis, WorldFilter worlds) {
            this.messages = messages;
            this.mode = mode;
            this.cooldownMillis = cooldownMillis;
            this.worlds = worlds;
        }
    }

    static final class Replacement {
        public final String key;
        public final List<String> messages;
        public final DeliveryMode mode;
        public final long cooldownMillis;
        public final WorldFilter worlds;

        Replacement(String key, MessageDefinition definition) {
            this.key = key;
            this.messages = definition.messages;
            this.mode = definition.mode;
            this.cooldownMillis = definition.cooldownMillis;
            this.worlds = definition.worlds;
        }

    }
}

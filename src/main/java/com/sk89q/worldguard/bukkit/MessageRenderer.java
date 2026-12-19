package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.util.MMSupport;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.sk89q.worldguard.bukkit.BukkitMessages.*;

final class MessageRenderer {
    private static final Pattern PLACEHOLDER_MARKER =
            Pattern.compile("@wgarg:([A-Za-z][A-Za-z0-9]*):([A-Za-z0-9_-]*)(?::(component))?@");
    static final Pattern MESSAGE_TOKEN = Pattern.compile("@wg:([A-Za-z0-9]+)@");

    private MessageRenderer() {
    }

    static List<String> render(String input, boolean preserveEmptyLines, Player recipient,
                               Map<String, Replacement> available, String prefix) {
        if (input == null || input.isEmpty()) return List.of();
        if (!input.contains("@wg:")) {
            String value = replacePlaceholder(input, "prefix", prefix);
            return preserveEmptyLines || !value.isEmpty() ? List.of(value) : List.of();
        }

        List<String> rendered = List.of(input);
        for (int pass = 0; pass < 16; pass++) {
            List<String> previous = rendered;
            if (previous.size() == 1) {
                rendered = expandSource(previous.get(0), recipient, available);
            } else {
                List<String> next = new ArrayList<>(previous.size());
                for (String source : previous) next.addAll(expandSource(source, recipient, available));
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

    private static List<String> expandSource(String source, Player recipient, Map<String, Replacement> available) {
        if (!source.contains("@wg:")) return List.of(source);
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

    private static String decodePlaceholder(String encoded) {
        try {
            return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return "";
        }
    }
}

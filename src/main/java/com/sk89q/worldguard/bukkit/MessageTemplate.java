package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.util.MMSupport;
import net.kyori.adventure.text.Component;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

final class MessageTemplate {
    private static final Base64.Encoder PLACEHOLDER_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private MessageTemplate() {
    }

    private static String token(String key) {
        return "@wg:" + key + "@";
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
}

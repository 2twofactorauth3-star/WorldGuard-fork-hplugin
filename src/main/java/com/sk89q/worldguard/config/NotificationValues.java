package com.sk89q.worldguard.config;

import com.sk89q.util.yaml.YAMLProcessor;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;

import java.util.ArrayList;
import java.util.List;

final class NotificationValues {
    private NotificationValues() {
    }

    static Sound readSound(YAMLProcessor config, String path) {
        if (!config.getBoolean(path + ".enable", false)) return null;
        return Sound.sound(Key.key(config.getString(path + ".type", "minecraft:block.note_block.pling")),
                Sound.Source.MASTER,
                (float) boundedNumber(config, path + ".volume", 1, 0, 10),
                (float) boundedNumber(config, path + ".pitch", 1, 0.01, 2));
    }

    static List<String> readLines(Object value) {
        if (value instanceof String line) return List.of(line);
        if (!(value instanceof List<?> lines)) return List.of();
        List<String> result = new ArrayList<>(lines.size());
        for (Object line : lines) {
            if (line != null) result.add(String.valueOf(line));
        }
        return List.copyOf(result);
    }

    static long seconds(YAMLProcessor config, String path, double fallback) {
        double value = number(config, path, fallback);
        return value < 0 ? -1 : (long) Math.min(value * 1_000_000_000, Long.MAX_VALUE);
    }

    static double boundedNumber(YAMLProcessor config, String path, double fallback, double min, double max) {
        return Math.clamp(number(config, path, fallback), min, max);
    }

    static double number(YAMLProcessor config, String path, double fallback) {
        Object raw = config.getProperty(path);
        double value = raw == null ? fallback : Double.parseDouble(String.valueOf(raw));
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Invalid number: " + path);
        return value;
    }
}

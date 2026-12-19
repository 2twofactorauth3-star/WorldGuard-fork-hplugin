package com.sk89q.worldguard.bukkit;

import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldedit.math.BlockVector3;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

record SpawnPortals(boolean enabled, Set<String> worlds, Route nether, Route end) {
    private static final String ROOT = "settings.spawnPortals.";

    static SpawnPortals disabled() {
        return new SpawnPortals(false, Set.of(), null, null);
    }

    static SpawnPortals load(YAMLProcessor config, Logger logger) {
        if (!config.getBoolean(ROOT + "enable", true)) return disabled();
        return new SpawnPortals(true, Set.copyOf(config.getStringList(ROOT + "worlds", List.of("spawn"))),
                route(config, logger, "nether", "world_nether"),
                route(config, logger, "end", "world_the_end"));
    }

    private static Route route(YAMLProcessor config, Logger logger, String key, String fallback) {
        String path = ROOT + key + ".";
        try {
            String name = config.getString(path + "destination", fallback).trim();
            int radius = integer(config, path + "searchRadius", 256, 0, 256);
            BlockVector3 exit = null;
            if (config.getBoolean(path + "exit.enable", false)) {
                exit = BlockVector3.at(
                        integer(config, path + "exit.x", null, -29999984, 29999983),
                        integer(config, path + "exit.y", null, -2048, 2047),
                        integer(config, path + "exit.z", null, -29999984, 29999983));
            }
            Set<String> allowed = new HashSet<>();
            for (String id : config.getStringList(path + "allowedRegions", List.of())) {
                String normalized = id.trim().toLowerCase(Locale.ROOT);
                if (normalized.isEmpty() || normalized.contains("*")) {
                    throw new IllegalArgumentException(path + "allowedRegions");
                }
                allowed.add(normalized);
            }
            return new Route(name, exit, radius, Set.copyOf(allowed));
        } catch (IllegalArgumentException ex) {
            logger.warning("Invalid portal setting: " + ex.getMessage());
            return new Route("", null, 0, Set.of());
        }
    }

    private static int integer(YAMLProcessor config, String path, Integer fallback, int min, int max) {
        Object raw = config.getProperty(path);
        if (raw == null && fallback != null) return fallback;
        if (!(raw instanceof Number number) || number.doubleValue() != number.intValue()
                || number.intValue() < min || number.intValue() > max) {
            throw new IllegalArgumentException(path);
        }
        return number.intValue();
    }

    record Route(String destination, BlockVector3 exit, int searchRadius, Set<String> allowedRegions) {
        Location center(World world) {
            if (exit == null) return world.getSpawnLocation();
            return new Location(world, exit.x() + 0.5, exit.y(), exit.z() + 0.5);
        }
    }
}

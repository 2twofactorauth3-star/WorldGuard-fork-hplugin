package com.sk89q.worldguard.config;

import com.sk89q.util.yaml.YAMLProcessor;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ExplosionSettings {
    public final boolean enabled;
    public final float maximumPower;
    public final Profile defaults;
    public final Map<String, Profile> worlds;

    private ExplosionSettings(YAMLProcessor config) {
        enabled = config.getBoolean("settings.enable", false);
        maximumPower = (float) number(config, "settings.maximumPower", 32, 1, 32);
        defaults = new Profile(config, "settings.", null);
        Map<String, Profile> overrides = new HashMap<>();
        List<String> names = config.getKeys("settings.worlds");
        if (names != null) {
            for (String name : names) overrides.put(name, new Profile(config, "settings.worlds." + name + ".", defaults));
        }
        worlds = Map.copyOf(overrides);
    }

    public static ExplosionSettings read(YAMLProcessor config) {
        return new ExplosionSettings(config);
    }

    public Profile profile(String world) {
        return worlds.getOrDefault(world, defaults);
    }

    public enum Type {
        TNT("tnt", 4, true),
        TNT_MINECART("tntMinecart", 4, true),
        CREEPER("creeper", 3, true),
        CHARGED_CREEPER("chargedCreeper", 6, true),
        WITHER("wither", 7, true),
        WITHER_SKULL("witherSkull", 1, true),
        FIREBALL("fireball", 1, false),
        END_CRYSTAL("endCrystal", 6, false),
        BED("bed", 5, false),
        RESPAWN_ANCHOR("respawnAnchor", 5, false),
        OTHER("other", 4, false);

        public final String id;
        public final float basePower;
        public final boolean boosted;

        Type(String id, float basePower, boolean boosted) {
            this.id = id;
            this.basePower = basePower;
            this.boosted = boosted;
        }
    }

    public enum PowerMode {
        MULTIPLIER, FIXED
    }

    public static final class Profile {
        public final boolean enabled;
        public final boolean fireEnabled;
        public final Map<Type, Rule> rules;

        private Profile(YAMLProcessor config, String prefix, Profile fallback) {
            enabled = config.getBoolean(prefix + "enable", true);
            fireEnabled = config.getBoolean(prefix + "fire.enable", fallback != null && fallback.fireEnabled);
            Map<Type, Rule> values = new EnumMap<>(Type.class);
            for (Type type : Type.values()) {
                Rule previous = fallback == null ? null : fallback.rules.get(type);
                values.put(type, new Rule(config, prefix + "types." + type.id, type, previous));
            }
            rules = Map.copyOf(values);
        }
    }

    public static final class Rule {
        public final boolean enabled;
        public final PowerMode powerMode;
        public final float powerValue;
        public final float basePower;
        public final double damageMultiplier;
        public final double maximumDamage;
        public final boolean itemDamageEnabled;

        private Rule(YAMLProcessor config, String path, Type type, Rule fallback) {
            enabled = config.getBoolean(path + ".enable", fallback == null || fallback.enabled);
            itemDamageEnabled = config.getBoolean(path + ".items.damage.enable", fallback != null && fallback.itemDamageEnabled);
            String mode = config.getString(path + ".power.mode",
                    fallback == null ? "multiplier" : fallback.powerMode.name());
            powerMode = PowerMode.valueOf(mode.toUpperCase(Locale.ROOT));
            powerValue = (float) number(config, path + ".power.value",
                    fallback == null ? type.boosted ? 1.5 : 1 : fallback.powerValue, 0, 32);
            basePower = (float) number(config, path + ".power.basePower",
                    fallback == null ? type.basePower : fallback.basePower, 0, 32);
            damageMultiplier = number(config, path + ".damage.multiplier",
                    fallback == null ? 1 : fallback.damageMultiplier, 0, 100);
            maximumDamage = number(config, path + ".damage.maximum",
                    fallback == null ? -1 : fallback.maximumDamage, -1, 1000000);
            if (maximumDamage < 0 && maximumDamage != -1) {
                throw new IllegalArgumentException(path + ".damage.maximum must be -1 or non-negative");
            }
        }

        public float power(float original, float maximum) {
            return Math.min(maximum, powerMode == PowerMode.FIXED ? powerValue : original * powerValue);
        }

        public double damage(double original) {
            double damage = original * damageMultiplier;
            return maximumDamage < 0 ? damage : Math.min(maximumDamage, damage);
        }
    }

    private static double number(YAMLProcessor config, String path, double fallback, double min, double max) {
        Object input = config.getProperty(path);
        if (input == null) return fallback;
        if (!(input instanceof Number value) || !Double.isFinite(value.doubleValue())
                || value.doubleValue() < min || value.doubleValue() > max) {
            throw new IllegalArgumentException("Invalid number at " + path + "; expected " + min + ".." + max);
        }
        return value.doubleValue();
    }
}

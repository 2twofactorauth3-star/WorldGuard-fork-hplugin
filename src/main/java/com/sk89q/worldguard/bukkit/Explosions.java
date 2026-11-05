package com.sk89q.worldguard.bukkit;

import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldguard.bukkit.util.Events;
import com.sk89q.worldguard.bukkit.util.ExplosionTerrain;
import com.sk89q.worldguard.config.ExplosionSettings;
import com.sk89q.worldguard.config.ExplosionSettings.Profile;
import com.sk89q.worldguard.config.ExplosionSettings.Rule;
import com.sk89q.worldguard.config.ExplosionSettings.Type;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.AbstractWindCharge;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Item;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Wither;
import org.bukkit.entity.WitherSkull;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

final class Explosions implements Listener {
    private final WorldGuardPlugin plugin;
    private final ConcurrentMap<UUID, Prime> primed = new ConcurrentHashMap<>();
    private final AtomicLong nextCleanup = new AtomicLong();
    private volatile ExplosionSettings settings;

    Explosions(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    void load() {
        File file = new File(plugin.getDataFolder(), "explosions.yml");
        plugin.createDefaultConfiguration(file, "explosions.yml");
        YAMLProcessor config = new CommentedYamlProcessor(file,
                () -> plugin.getDefaultConfigurationResource("explosions.yml"), plugin.getLogger());
        try {
            BukkitConfigValidator.validateNoDuplicateKeys(plugin, file);
            config.load();
            settings = ExplosionSettings.read(config);
        } catch (IOException | YAMLException | IllegalArgumentException e) {
            plugin.getLogger().log(Level.SEVERE, "@wglog:unableLoadExplosions@", e);
        }
    }

    void close() {
        primed.clear();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrimeFire(ExplosionPrimeEvent event) {
        Profile profile = profile(settings, event.getEntity().getWorld().getName());
        if (profile != null && !profile.fireEnabled) event.setFire(false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (event.getCause() != BlockIgniteEvent.IgniteCause.EXPLOSION) return;
        Profile profile = profile(settings, event.getBlock().getWorld().getName());
        if (profile != null && !profile.fireEnabled) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPrime(ExplosionPrimeEvent event) {
        ExplosionSettings current = settings;
        Rule rule = rule(current, event.getEntity().getWorld().getName(), type(event.getEntity()));
        if (rule == null || !Float.isFinite(event.getRadius()) || event.getRadius() < 0) return;
        long now = System.nanoTime();
        cleanup(now);
        primed.put(event.getEntity().getUniqueId(), new Prime(rule, event.getRadius(), current.maximumPower,
                now + 5_000_000_000L));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!destroysBlocks(event.getExplosionResult())) return;
        Entity source = event.getEntity();
        Prime prime = primed.get(source.getUniqueId());
        ExplosionSettings current = settings;
        Rule rule = prime == null ? rule(current, event.getLocation().getWorld().getName(), type(source)) : prime.rule;
        if (rule == null) return;
        float original = prime == null ? rule.basePower : prime.radius;
        float power = rule.power(original, prime == null ? current.maximumPower : prime.maximumPower);
        if (power == original) return;
        replaceTerrain(event.blockList(), event.getLocation(), power,
                source instanceof WitherSkull skull && skull.isCharged());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityExplodeComplete(EntityExplodeEvent event) {
        primed.remove(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!destroysBlocks(event.getExplosionResult())) return;
        ExplosionSettings current = settings;
        Rule rule = rule(current, event.getBlock().getWorld().getName(), type(event.getExplodedBlockState().getType()));
        if (rule == null) return;
        float power = rule.power(rule.basePower, current.maximumPower);
        if (power == rule.basePower) return;
        replaceTerrain(event.blockList(), event.getBlock().getLocation().add(0.5, 0.5, 0.5), power, false);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!Events.isExplosionCause(event.getCause())) return;
        Entity source = event.getDamageSource().getDirectEntity();
        if (source == null && event instanceof EntityDamageByEntityEvent damage) source = damage.getDamager();
        Prime prime = source == null ? null : primed.get(source.getUniqueId());
        Rule rule = prime == null ? damageRule(event, source) : prime.rule;
        if (rule == null) return;
        if (event.getEntity() instanceof Item && !rule.itemDamageEnabled) {
            event.setCancelled(true);
            return;
        }
        double damage = rule.damage(event.getDamage());
        if (damage != event.getDamage()) event.setDamage(damage);
    }

    private Rule damageRule(EntityDamageEvent event, Entity source) {
        Type type = source == null ? Type.OTHER : type(source);
        if (source == null && event instanceof EntityDamageByBlockEvent damage && damage.getDamagerBlockState() != null) {
            type = type(damage.getDamagerBlockState().getType());
        }
        return rule(settings, event.getEntity().getWorld().getName(), type);
    }

    private void replaceTerrain(List<Block> blocks, Location center, float power, boolean chargedSkull) {
        try {
            List<Block> replacement = ExplosionTerrain.calculate(center, power, chargedSkull, plugin.isFolia());
            blocks.clear();
            blocks.addAll(replacement);
        } catch (IllegalArgumentException | IllegalStateException e) {
            plugin.getLogger().log(Level.WARNING, "@wglog:explosionTerrainFailed@", e);
        }
    }

    private void cleanup(long now) {
        long next = nextCleanup.get();
        if (now < next || !nextCleanup.compareAndSet(next, now + 1_000_000_000L)) return;
        primed.values().removeIf(prime -> now >= prime.expiresAt);
    }

    private static Rule rule(ExplosionSettings settings, String world, Type type) {
        Profile profile = profile(settings, world);
        if (profile == null) return null;
        Rule rule = profile.rules.get(type);
        return rule.enabled ? rule : null;
    }

    private static Profile profile(ExplosionSettings settings, String world) {
        if (settings == null || !settings.enabled) return null;
        Profile profile = settings.profile(world);
        return profile.enabled ? profile : null;
    }

    static Type type(Entity entity) {
        return switch (entity) {
            case TNTPrimed ignored -> Type.TNT;
            case ExplosiveMinecart ignored -> Type.TNT_MINECART;
            case Creeper creeper -> creeper.isPowered() ? Type.CHARGED_CREEPER : Type.CREEPER;
            case Wither ignored -> Type.WITHER;
            case WitherSkull ignored -> Type.WITHER_SKULL;
            case EnderCrystal ignored -> Type.END_CRYSTAL;
            case AbstractWindCharge ignored -> Type.OTHER;
            case Fireball ignored -> Type.FIREBALL;
            default -> Type.OTHER;
        };
    }

    private static Type type(Material material) {
        if (material == Material.RESPAWN_ANCHOR) return Type.RESPAWN_ANCHOR;
        return material.name().endsWith("_BED") ? Type.BED : Type.OTHER;
    }

    private static boolean destroysBlocks(ExplosionResult result) {
        return result == ExplosionResult.DESTROY || result == ExplosionResult.DESTROY_WITH_DECAY;
    }

    private static final class Prime {
        public final Rule rule;
        public final float radius;
        public final float maximumPower;
        public final long expiresAt;

        private Prime(Rule rule, float radius, float maximumPower, long expiresAt) {
            this.rule = rule;
            this.radius = radius;
            this.maximumPower = maximumPower;
            this.expiresAt = expiresAt;
        }
    }
}

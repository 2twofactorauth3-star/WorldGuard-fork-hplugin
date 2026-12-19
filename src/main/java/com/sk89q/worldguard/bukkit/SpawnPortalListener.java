package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.SpawnPortals.Route;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

final class SpawnPortalListener implements Listener {
    private record SearchKey(UUID world, SpawnPortals settings) {
    }

    private final WorldGuardPlugin plugin;
    private final Map<SearchKey, CompletableFuture<Location>> searches = new ConcurrentHashMap<>();
    private final Map<String, Long> alerts = new ConcurrentHashMap<>();
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();

    SpawnPortalListener(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    static Route destination(SpawnPortals settings, String source, TeleportCause cause) {
        if (!settings.enabled() || !settings.worlds().contains(source)) return null;
        return switch (cause) {
            case NETHER_PORTAL -> settings.nether();
            case END_PORTAL -> settings.end();
            default -> null;
        };
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        SpawnPortals settings = plugin.getConfigManager().spawnPortals;
        Location from = event.getFrom();
        Route route = destination(settings, from.getWorld().getName(), event.getCause());
        if (route == null) return;
        String name = route.destination();
        event.setCancelled(true);
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        World target = name.isEmpty() ? null : plugin.getServer().getWorld(name);
        World.Environment expected = event.getCause() == TeleportCause.NETHER_PORTAL
                ? World.Environment.NETHER : World.Environment.THE_END;
        if (target == null || target == from.getWorld() || target.getEnvironment() != expected) {
            unavailable(player, name);
            return;
        }
        Location origin = from.clone();
        if (!pending.add(id)) return;
        resolve(target, route, settings)
                .exceptionally(error -> {
                    plugin.getLogger().log(Level.WARNING, "spawnPortals: " + name, error);
                    return null;
                })
                .thenComposeAsync(exit -> {
                    if (!player.isOnline() || player.isDead() || player.getWorld() != origin.getWorld()
                            || player.getLocation().distanceSquared(origin) > 4
                            || plugin.getConfigManager().spawnPortals != settings) {
                        return CompletableFuture.completedFuture(false);
                    }
                    if (exit == null || plugin.getServer().getWorld(name) != target || !PortalLanding.accessible(exit, route)) {
                        unavailable(player, name);
                        return CompletableFuture.completedFuture(false);
                    }
                    return player.teleportAsync(exit.clone());
                }, task -> {
                    if (!plugin.isEnabled() || !player.getScheduler().execute(plugin, task, () -> pending.remove(id), 1)) {
                        pending.remove(id);
                    }
                })
                .whenComplete((success, error) -> {
                    pending.remove(id);
                    if (error != null) plugin.getLogger().log(Level.WARNING, "spawnPortals: " + name, error);
                });
    }

    private CompletableFuture<Location> resolve(World target, Route route, SpawnPortals settings) {
        SearchKey id = new SearchKey(target.getUID(), settings);
        var result = searches.computeIfAbsent(id, ignored -> CompletableFuture.completedFuture(target)
                .thenCompose(world -> new PortalSearch(plugin, route.center(world), route, settings).start())
                .orTimeout(120, TimeUnit.SECONDS));
        result.whenComplete((exit, failure) -> {
            if (searches.remove(id, result) && exit == null && plugin.isEnabled()
                    && plugin.getConfigManager().spawnPortals == settings) {
                alert(route.destination());
            }
        });
        return result;
    }

    private void unavailable(Player player, String name) {
        alert(name);
        player.setPortalCooldown(100);
        plugin.getMessages().send(player, "@wg:spawnPortalUnavailable@");
    }

    private void alert(String name) {
        long now = System.nanoTime();
        alerts.compute(name, (key, previous) -> {
            if (previous != null && now - previous < TimeUnit.SECONDS.toNanos(60)) return previous;
            plugin.getLogger().warning("@wglog:spawnPortalFailed@" + name);
            plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> {
                for (Player admin : plugin.getServer().getOnlinePlayers()) {
                    admin.getScheduler().run(plugin, task -> {
                        if (admin.hasPermission("worldguard.reload")) {
                            plugin.getMessages().send(admin, BukkitMessages.template("spawnPortalFailed", "world", name));
                        }
                    }, null);
                }
            });
            return now;
        });
    }
}

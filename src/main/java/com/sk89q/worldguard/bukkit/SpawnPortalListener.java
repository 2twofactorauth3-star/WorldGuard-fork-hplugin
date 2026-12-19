package com.sk89q.worldguard.bukkit;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.BukkitConfigurationManager.SpawnPortals;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.protection.association.Associables;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.managers.RegionManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

final class SpawnPortalListener implements Listener {
    private static final int RADIUS = 7;
    private static final int VERTICAL_RANGE = 32;
    private final WorldGuardPlugin plugin;
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();

    SpawnPortalListener(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    static String destination(SpawnPortals settings, String source, TeleportCause cause) {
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
        String name = destination(settings, from.getWorld().getName(), event.getCause());
        if (name == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        World target = name.isEmpty() ? null : plugin.getServer().getWorld(name);
        World.Environment expected = event.getCause() == TeleportCause.NETHER_PORTAL
                ? World.Environment.NETHER : World.Environment.THE_END;
        if (target == null || target == from.getWorld() || target.getEnvironment() != expected) {
            unavailable(player);
            return;
        }
        Location origin = from.clone();
        Location spawn = target.getSpawnLocation();
        if (!pending.add(id)) return;
        CompletableFuture.completedFuture(spawn)
                .thenCompose(location -> search(location, 0))
                .orTimeout(10, TimeUnit.SECONDS)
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
                    if (exit == null || plugin.getServer().getWorld(name) != target || !accessible(exit)) {
                        unavailable(player);
                        return CompletableFuture.completedFuture(false);
                    }
                    return player.teleportAsync(exit);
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

    private void unavailable(Player player) {
        player.setPortalCooldown(100);
        plugin.getMessages().send(player, "@wg:spawnPortalUnavailable@");
    }

    private CompletableFuture<Location> search(Location spawn, int index) {
        World world = spawn.getWorld();
        int x = spawn.getBlockX();
        int z = spawn.getBlockZ();
        int cx = (index & 1) == 0 ? x >> 4 : adjacentChunk(x);
        int cz = (index & 2) == 0 ? z >> 4 : adjacentChunk(z);
        if ((index & 1) != 0 && cx == (x >> 4) || (index & 2) != 0 && cz == (z >> 4)) {
            return next(spawn, index);
        }
        return world.getChunkAtAsync(cx, cz).thenCompose(chunk ->
                CompletableFuture.supplyAsync(() -> {
                    if (chunk == null || !world.isChunkLoaded(cx, cz)) return null;
                    RegionManager manager = manager(world);
                    return manager == null ? null : findExit(spawn, cx, cz, manager);
                }, task -> plugin.getServer().getRegionScheduler().execute(plugin, world, cx, cz, task))
        ).thenCompose(exit -> exit == null ? next(spawn, index) : CompletableFuture.completedFuture(exit));
    }

    private static int adjacentChunk(int coordinate) {
        return (coordinate + ((coordinate & 15) < 8 ? -RADIUS : RADIUS)) >> 4;
    }

    private CompletableFuture<Location> next(Location spawn, int index) {
        return index == 3 ? CompletableFuture.completedFuture(null) : search(spawn, index + 1);
    }

    private static RegionManager manager(World world) {
        return ((BukkitRegionContainer) WorldGuard.getInstance().getPlatform().getRegionContainer()).get(world);
    }

    private static boolean accessible(Location exit) {
        RegionManager manager = manager(exit.getWorld());
        return manager != null && accessible(manager, exit.getBlockX(), exit.getBlockY(), exit.getBlockZ());
    }

    static boolean accessible(RegionManager manager, int x, int y, int z) {
        for (int dy = -1; dy <= 1; dy++) {
            var regions = manager.getApplicableRegions(BlockVector3.at(x, y + dy, z));
            if (regions.isVirtual() || !regions.testState(Associables.constant(Association.NON_MEMBER), Flags.ENTRY)) {
                return false;
            }
            for (var region : regions) {
                if (region.hasMembersOrOwners()) return false;
            }
        }
        return true;
    }

    static Location findExit(Location spawn, int cx, int cz, RegionManager manager) {
        World world = spawn.getWorld();
        int min = world.getMinHeight() + 1;
        int max = Math.min(world.getMaxHeight(), world.getMinHeight() + world.getLogicalHeight()) - 2;
        int center = Math.clamp(spawn.getBlockY(), min, max);
        Location candidate = spawn.clone();
        for (int radius = 0; radius <= RADIUS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int x = spawn.getBlockX() + dx;
                if ((x >> 4) != cx) continue;
                for (int dz = -radius; dz <= radius; dz++) {
                    int z = spawn.getBlockZ() + dz;
                    if ((z >> 4) != cz || Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    candidate.setX(x + 0.5);
                    candidate.setZ(z + 0.5);
                    if (!world.getWorldBorder().isInside(candidate)) continue;
                    for (int step = 0; step <= VERTICAL_RANGE * 2; step++) {
                        int y = center + ((step & 1) == 0 ? -(step / 2) : step / 2 + 1);
                        if (y < min || y > max || !world.getBlockAt(x, y, z).isEmpty()) continue;
                        if (!safeFloor(world.getBlockAt(x, y - 1, z))
                                || !world.getBlockAt(x, y + 1, z).isEmpty()
                                || !accessible(manager, x, y, z)) continue;
                        candidate.setY(y);
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    private static boolean safeFloor(Block block) {
        if (block.isEmpty()) return false;
        Material type = block.getType();
        return type != Material.MAGMA_BLOCK && type != Material.BEDROCK && type != Material.CACTUS
                && type != Material.CAMPFIRE && type != Material.SOUL_CAMPFIRE
                && block.getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.FULL);
    }
}

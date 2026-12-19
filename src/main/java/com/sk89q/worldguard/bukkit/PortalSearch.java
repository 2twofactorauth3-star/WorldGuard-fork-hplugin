package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.SpawnPortals.Route;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class PortalSearch {
    private final WorldGuardPlugin plugin;
    private final Location center;
    private final Route route;
    private final SpawnPortals settings;
    private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);

    PortalSearch(WorldGuardPlugin plugin, Location center, Route route, SpawnPortals settings) {
        this.settings = settings;
        this.plugin = plugin;
        this.center = center;
        this.route = route;
    }

    CompletableFuture<Location> start() {
        World world = center.getWorld();
        RegionManager manager = PortalLanding.manager(world);
        if (manager == null) return CompletableFuture.completedFuture(null);
        if (route.exit() != null) {
            if (!world.getWorldBorder().isInside(center)) return CompletableFuture.completedFuture(null);
            return at(center, false);
        }
        Location saved = PortalPlatform.saved(world, manager);
        if (saved == null && manager.getRegion(PortalPlatform.id(world)) != null) {
            return CompletableFuture.completedFuture(null);
        }
        if (saved != null && inRange(saved) && world.getWorldBorder().isInside(saved)) {
            return at(saved, true).thenCompose(exit -> exit != null
                    ? CompletableFuture.completedFuture(exit) : findNew());
        }
        return findNew();
    }

    private boolean inRange(Location point) {
        double dx = point.getBlockX() - center.getBlockX();
        double dz = point.getBlockZ() - center.getBlockZ();
        return dx * dx + dz * dz <= route.searchRadius() * route.searchRadius();
    }

    private CompletableFuture<Location> findNew() {
        return search(chunks(center.getBlockX(), center.getBlockZ(), route.searchRadius()), 0);
    }

    private CompletableFuture<Location> at(Location point, boolean repair) {
        World world = point.getWorld();
        int cx = point.getBlockX() >> 4;
        int cz = point.getBlockZ() >> 4;
        return world.getChunkAtAsync(cx, cz).thenCompose(chunk -> CompletableFuture.supplyAsync(() -> {
            if (!active() || chunk == null || !world.isChunkLoaded(cx, cz)) return null;
            RegionManager manager = PortalLanding.manager(world);
            if (manager == null) return null;
            boolean ready = repair ? PortalPlatform.prepare(point, manager, true)
                    : PortalLanding.manual(point, manager, route);
            return ready ? point : null;
        }, task -> plugin.getServer().getRegionScheduler().execute(plugin, world, cx, cz, task)));
    }

    private boolean active() {
        return plugin.isEnabled() && plugin.getConfigManager().spawnPortals == settings
                && plugin.getServer().getWorld(route.destination()) == center.getWorld()
                && System.nanoTime() - deadline < 0;
    }

    static List<Candidate> chunks(int x, int z, int radius) {
        List<Candidate> candidates = new ArrayList<>();
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                int dx = Math.clamp(x, cx << 4, (cx << 4) + 15) - x;
                int dz = Math.clamp(z, cz << 4, (cz << 4) + 15) - z;
                int distance = dx * dx + dz * dz;
                if (distance <= radius * radius) candidates.add(new Candidate(cx, cz, distance));
            }
        }
        candidates.sort(Comparator.comparingInt(Candidate::distanceSquared));
        return candidates;
    }

    private CompletableFuture<Location> search(List<Candidate> chunks, int index) {
        if (index >= chunks.size() || !active()) {
            return CompletableFuture.completedFuture(null);
        }
        World world = center.getWorld();
        RegionManager current = PortalLanding.manager(world);
        if (current == null) return CompletableFuture.completedFuture(null);
        int cursor = index;
        while (cursor < chunks.size() && covered(current, world, chunks.get(cursor))) cursor++;
        if (cursor >= chunks.size()) return CompletableFuture.completedFuture(null);
        Candidate next = chunks.get(cursor);
        int following = cursor + 1;
        return world.getChunkAtAsync(next.x, next.z).thenCompose(chunk -> {
            if (chunk == null) return CompletableFuture.<Location>completedFuture(null);
            return CompletableFuture.supplyAsync(() -> {
                if (!active() || !world.isChunkLoaded(next.x, next.z)) return null;
                RegionManager manager = PortalLanding.manager(world);
                if (manager == null) return null;
                return PortalLanding.findExit(center, next.x, next.z, manager, route);
            }, task -> plugin.getServer().getRegionScheduler().execute(plugin, world, next.x, next.z, task));
        }).thenCompose(exit -> exit == null ? search(chunks, following) : CompletableFuture.completedFuture(exit));
    }

    private static boolean covered(RegionManager manager, World world, Candidate chunk) {
        int x = chunk.x << 4;
        int z = chunk.z << 4;
        int bottom = world.getMinHeight();
        int top = bottom + world.getLogicalHeight() - 1;
        var regions = manager.getApplicableRegions(BlockVector3.at(x + 8, (bottom + top) >> 1, z + 8));
        for (var region : regions) {
            if (region instanceof ProtectedCuboidRegion && region.contains(x + 2, bottom, z + 2)
                    && region.contains(x + 13, top, z + 13)) return true;
        }
        return false;
    }

    record Candidate(int x, int z, int distanceSquared) {
    }
}

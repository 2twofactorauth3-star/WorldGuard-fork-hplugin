package com.sk89q.worldguard.bukkit;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.SpawnPortals.Route;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.protection.association.Associables;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.managers.RegionManager;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;

import java.util.Set;

final class PortalLanding {
    private PortalLanding() {
    }

    static RegionManager manager(World world) {
        return ((BukkitRegionContainer) WorldGuard.getInstance().getPlatform().getRegionContainer()).get(world);
    }

    static boolean accessible(Location exit, Route route) {
        RegionManager manager = manager(exit.getWorld());
        return manager != null && accessible(manager, exit.getBlockX(), exit.getBlockY(), exit.getBlockZ(), route.allowedRegions());
    }

    static boolean accessible(RegionManager manager, int x, int y, int z, Set<String> allowedRegions) {
        for (int dy = -1; dy <= 1; dy++) {
            var regions = manager.getApplicableRegions(BlockVector3.at(x, y + dy, z));
            if (regions.isVirtual() || !regions.testState(Associables.constant(Association.NON_MEMBER), Flags.ENTRY)) {
                return false;
            }
            for (var region : regions) {
                if (region.hasMembersOrOwners() && !allowedRegions.contains(region.getId())) return false;
            }
        }
        return true;
    }

    static boolean validHeight(World world, int y) {
        int ceiling = Math.min(world.getMaxHeight(), world.getMinHeight() + world.getLogicalHeight());
        if (world.getEnvironment() == World.Environment.NETHER) ceiling = Math.min(ceiling, 127);
        return y > world.getMinHeight() && y <= ceiling - 3;
    }

    static boolean manual(Location exit, RegionManager manager, Route route) {
        World world = exit.getWorld();
        int x = exit.getBlockX();
        int y = exit.getBlockY();
        int z = exit.getBlockZ();
        return validHeight(world, y) && world.getWorldBorder().isInside(exit)
                && safeFloor(world.getBlockAt(x, y - 1, z))
                && world.getBlockAt(x, y, z).isEmpty()
                && world.getBlockAt(x, y + 1, z).isEmpty()
                && accessible(manager, x, y, z, route.allowedRegions());
    }

    static Location findExit(Location spawn, int cx, int cz, RegionManager manager, Route route) {
        World world = spawn.getWorld();
        int min = world.getMinHeight() + 2;
        int max = Math.min(world.getMaxHeight(), world.getMinHeight() + world.getLogicalHeight()) - 3;
        if (world.getEnvironment() == World.Environment.NETHER) max = Math.min(max, 124);
        boolean end = world.getEnvironment() == World.Environment.THE_END;
        int limit = route.searchRadius() * route.searchRadius();
        Location candidate = spawn.clone();
        int startX = Math.clamp(spawn.getBlockX(), (cx << 4) + 2, (cx << 4) + 13);
        int startZ = Math.clamp(spawn.getBlockZ(), (cz << 4) + 2, (cz << 4) + 13);
        for (int ring = 0; ring < 12; ring++) {
            for (int x = startX - ring; x <= startX + ring; x++) {
                for (int z = startZ - ring; z <= startZ + ring; z++) {
                    if ((x >> 4) != cx || (z >> 4) != cz || !PortalPlatform.insideChunk(x, z)
                            || Math.max(Math.abs(x - startX), Math.abs(z - startZ)) != ring) continue;
                    int dx = x - spawn.getBlockX();
                    int dz = z - spawn.getBlockZ();
                    int distance = dx * dx + dz * dz;
                    if (distance > limit) continue;
                    candidate.setX(x + 0.5);
                    candidate.setZ(z + 0.5);
                    if (!world.getWorldBorder().isInside(candidate)) continue;
                    int top = max;
                    if (end) {
                        int surface = world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE);
                        if (surface < world.getMinHeight()) continue;
                        top = Math.min(max, surface + 2);
                    }
                    int center = Math.clamp(spawn.getBlockY(), min, top);
                    for (int step = 0; step <= (top - min) * 2; step++) {
                        int y = center + ((step & 1) == 0 ? -(step / 2) : step / 2 + 1);
                        if (y < min || y > top || !world.getBlockAt(x, y - 1, z).isEmpty()) continue;
                        if (!safeFloor(world.getBlockAt(x, y - 2, z))) continue;
                        candidate.setY(y);
                        if (!manager.getApplicableRegions(BlockVector3.at(x, y, z)).getRegions().isEmpty()) continue;
                        if (PortalPlatform.prepare(candidate, manager, false)) return candidate;
                    }
                }
            }
        }
        return null;
    }

    static boolean safeFloor(Block block) {
        if (block.isEmpty() || block.isLiquid()) return false;
        Material type = block.getType();
        return switch (type) {
            case MAGMA_BLOCK, BEDROCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE, POWDER_SNOW, POINTED_DRIPSTONE,
                    SWEET_BERRY_BUSH, WITHER_ROSE, FIRE, SOUL_FIRE, LAVA, WATER, END_PORTAL, NETHER_PORTAL,
                    END_GATEWAY, END_PORTAL_FRAME, TNT -> false;
            default -> !type.hasGravity() && block.getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.FULL);
        };
    }
}

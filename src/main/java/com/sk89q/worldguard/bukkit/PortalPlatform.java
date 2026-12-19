package com.sk89q.worldguard.bukkit;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.protection.association.Associables;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.List;

final class PortalPlatform {
    private static final List<StateFlag> PROTECTION = List.of(
            Flags.BUILD, Flags.BLOCK_BREAK, Flags.BLOCK_PLACE, Flags.PVP, Flags.MOB_SPAWNING,
            Flags.CREEPER_EXPLOSION, Flags.OTHER_EXPLOSION, Flags.TNT, Flags.WITHER_DAMAGE,
            Flags.ENDERDRAGON_BLOCK_DAMAGE, Flags.PISTONS, Flags.FIRE_SPREAD, Flags.LAVA_FLOW, Flags.WATER_FLOW);

    private PortalPlatform() {
    }

    static String id(World world) {
        return "wg_portal_" + world.getUID();
    }

    static Location saved(World world, RegionManager manager) {
        ProtectedRegion region = manager.getRegion(id(world));
        if (!(region instanceof ProtectedCuboidRegion) || region.hasMembersOrOwners()
                || region.getParent() != null || region.getFlag(Flags.BUILD) != StateFlag.State.DENY) return null;
        BlockVector3 min = region.getMinimumPoint();
        if (!min.add(4, 4, 4).equals(region.getMaximumPoint())) return null;
        return new Location(world, min.x() + 2.5, min.y() + 2, min.z() + 2.5);
    }

    static boolean prepare(Location exit, RegionManager manager, boolean repair) {
        World world = exit.getWorld();
        int x = exit.getBlockX();
        int y = exit.getBlockY();
        int z = exit.getBlockZ();
        if (!insideChunk(x, z) || !PortalLanding.validHeight(world, y) || y < world.getMinHeight() + 2) return false;
        if (!PortalLanding.safeFloor(world.getBlockAt(x, y - 2, z))) return false;
        String id = id(world);
        ProtectedRegion previous = manager.getRegion(id);
        if (previous != null && saved(world, manager) == null) return false;
        if (repair && (previous == null || !previous.getMinimumPoint().equals(BlockVector3.at(x - 2, y - 2, z - 2)))) {
            return false;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (!clear(world, x + dx, y, z + dz, Math.abs(dx) <= 1 && Math.abs(dz) <= 1, repair)) return false;
            }
        }
        ProtectedCuboidRegion area = new ProtectedCuboidRegion(id,
                BlockVector3.at(x - 2, y - 2, z - 2), BlockVector3.at(x + 2, y + 2, z + 2));
        var regions = manager.getApplicableRegions(area);
        if (regions.isVirtual() || !regions.testState(Associables.constant(Association.NON_MEMBER), Flags.ENTRY)) {
            return false;
        }
        for (ProtectedRegion other : regions) {
            if (other != previous) return false;
        }
        if (!repair) {
            protect(area);
            manager.addRegion(area);
        } else {
            protect(previous);
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Block floor = world.getBlockAt(x + dx, y - 1, z + dz);
                if (floor.isEmpty()) floor.setType(Material.OBSIDIAN, false);
                if (floor.getType() != Material.OBSIDIAN) return false;
            }
        }
        return true;
    }

    private static void protect(ProtectedRegion region) {
        for (StateFlag flag : PROTECTION) {
            if (region.getFlag(flag) != StateFlag.State.DENY) region.setFlag(flag, StateFlag.State.DENY);
        }
    }

    static boolean insideChunk(int x, int z) {
        return (x & 15) >= 2 && (x & 15) <= 13 && (z & 15) >= 2 && (z & 15) <= 13;
    }

    private static boolean clear(World world, int x, int y, int z, boolean platform, boolean repair) {
        if (!world.getWorldBorder().isInside(new Location(world, x + 0.5, y, z + 0.5))) return false;
        Block base = world.getBlockAt(x, y - 2, z);
        if (!base.isEmpty() && !PortalLanding.safeFloor(base)) return false;
        Block floor = world.getBlockAt(x, y - 1, z);
        if (platform) {
            if (!floor.isEmpty() && !(repair && floor.getType() == Material.OBSIDIAN)) return false;
        } else if (!floor.isEmpty() && !PortalLanding.safeFloor(floor)) {
            return false;
        }
        for (int dy = 0; dy <= 2; dy++) {
            if (!world.getBlockAt(x, y + dy, z).isEmpty()) return false;
        }
        return true;
    }
}

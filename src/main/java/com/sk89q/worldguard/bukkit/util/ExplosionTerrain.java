package com.sk89q.worldguard.bukkit.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

public final class ExplosionTerrain {
    private static final double[][] DIRECTIONS = directions();

    private ExplosionTerrain() {
    }

    public static List<Block> calculate(Location center, float power, boolean chargedSkull, boolean folia) {
        if (!Float.isFinite(power) || power > 32) throw new IllegalArgumentException("Explosion terrain power exceeds 32");
        if (power <= 0) return List.of();
        return trace(center, power, new BlockReader(center, power, chargedSkull, folia), ThreadLocalRandom.current());
    }

    static List<Block> trace(Location center, float power, Reader reader, RandomGenerator random) {
        Grid grid = new Grid(center, power, reader);
        for (double[] direction : DIRECTIONS) cast(center, power, direction, grid, random);
        return grid.selected;
    }

    private static void cast(Location center, float power, double[] direction, Grid grid, RandomGenerator random) {
        float remaining = power * (0.7F + random.nextFloat() * 0.6F);
        double x = center.getX();
        double y = center.getY();
        double z = center.getZ();
        while (remaining > 0) {
            Sample sample = grid.sample(floor(x), floor(y), floor(z));
            if (sample == null) return;
            if (sample.resistance >= 0) remaining -= (sample.resistance + 0.3F) * 0.3F;
            if (remaining > 0 && sample.block != null && !sample.selected) {
                sample.selected = true;
                grid.selected.add(sample.block);
            }
            remaining -= 0.22500001F;
            x += direction[0];
            y += direction[1];
            z += direction[2];
        }
    }

    private static int floor(double value) {
        int integer = (int) value;
        return value < integer ? integer - 1 : integer;
    }

    private static double[][] directions() {
        List<double[]> rays = new ArrayList<>(1352);
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    if (x != 0 && x != 15 && y != 0 && y != 15 && z != 0 && z != 15) continue;
                    double dx = x / 15.0F * 2.0F - 1.0F;
                    double dy = y / 15.0F * 2.0F - 1.0F;
                    double dz = z / 15.0F * 2.0F - 1.0F;
                    double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    rays.add(new double[]{dx / length * 0.3, dy / length * 0.3, dz / length * 0.3});
                }
            }
        }
        return rays.toArray(double[][]::new);
    }

    interface Reader {
        Sample read(int x, int y, int z);
    }

    static final class Sample {
        public final Block block;
        public final float resistance;
        private boolean selected;

        Sample(Block block, float resistance) {
            this.block = block;
            this.resistance = resistance;
        }
    }

    private static final class Grid {
        private static final Sample BLOCKED = new Sample(null, Float.POSITIVE_INFINITY);
        public final List<Block> selected = new ArrayList<>();
        private final Sample[] samples;
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int size;
        private final Reader reader;

        private Grid(Location center, float power, Reader reader) {
            int reach = (int) Math.ceil(power * 1.8) + 1;
            size = reach * 2 + 1;
            minX = center.getBlockX() - reach;
            minY = center.getBlockY() - reach;
            minZ = center.getBlockZ() - reach;
            samples = new Sample[size * size * size];
            this.reader = reader;
        }

        private Sample sample(int x, int y, int z) {
            int dx = x - minX;
            int dy = y - minY;
            int dz = z - minZ;
            if (dx < 0 || dy < 0 || dz < 0 || dx >= size || dy >= size || dz >= size) return null;
            int index = (dx * size + dy) * size + dz;
            Sample sample = samples[index];
            if (sample == null) {
                sample = reader.read(x, y, z);
                samples[index] = sample == null ? BLOCKED : sample;
            }
            return sample == BLOCKED ? null : sample;
        }
    }

    private static final class BlockReader implements Reader {
        private static final Sample AIR = new Sample(null, -1);
        private final World world;
        private final boolean chargedSkull;
        private final boolean folia;
        private final Map<Material, MaterialProperties> materials = new EnumMap<>(Material.class);
        private final int minimumY;
        private final int maximumY;
        private final int minimumChunkX;
        private final int minimumChunkZ;
        private final int chunkWidth;
        private final byte[] chunks;

        private BlockReader(Location center, float power, boolean chargedSkull, boolean folia) {
            world = center.getWorld();
            this.chargedSkull = chargedSkull;
            this.folia = folia;
            minimumY = world.getMinHeight();
            maximumY = world.getMaxHeight();
            int reach = (int) Math.ceil(power * 1.8) + 1;
            minimumChunkX = center.getBlockX() - reach >> 4;
            minimumChunkZ = center.getBlockZ() - reach >> 4;
            chunkWidth = (center.getBlockX() + reach >> 4) - minimumChunkX + 1;
            int chunkDepth = (center.getBlockZ() + reach >> 4) - minimumChunkZ + 1;
            chunks = new byte[chunkWidth * chunkDepth];
        }

        @Override
        public Sample read(int x, int y, int z) {
            if (y < minimumY || y >= maximumY || !available(x >> 4, z >> 4)) return null;
            Block block = world.getBlockAt(x, y, z);
            Material type = block.getType();
            if (type.isAir()) return AIR;
            return new Sample(block, resistance(block, properties(block, type)));
        }

        private boolean available(int x, int z) {
            int index = (z - minimumChunkZ) * chunkWidth + x - minimumChunkX;
            byte status = chunks[index];
            if (status == 0) {
                boolean available = world.isChunkLoaded(x, z) && (!folia || Bukkit.isOwnedByCurrentRegion(world, x, z));
                chunks[index] = status = available ? (byte) 1 : (byte) 2;
            }
            return status == 1;
        }

        private MaterialProperties properties(Block block, Material type) {
            MaterialProperties properties = materials.get(type);
            if (properties != null) return properties;
            boolean unbreakable = type.getHardness() < 0;
            properties = new MaterialProperties(unbreakable ? Float.POSITIVE_INFINITY : type.getBlastResistance(),
                    block.getBlockData() instanceof Waterlogged,
                    unbreakable || chargedSkull && Tag.WITHER_IMMUNE.isTagged(type));
            materials.put(type, properties);
            return properties;
        }

        private float resistance(Block block, MaterialProperties properties) {
            float resistance = properties.resistance;
            if (properties.waterloggable && block.getBlockData() instanceof Waterlogged data && data.isWaterlogged()) {
                resistance = Math.max(resistance, Material.WATER.getBlastResistance());
            }
            if (chargedSkull && !properties.witherImmune) resistance = Math.min(0.8F, resistance);
            return resistance;
        }
    }

    private static final class MaterialProperties {
        public final float resistance;
        public final boolean waterloggable;
        public final boolean witherImmune;

        private MaterialProperties(float resistance, boolean waterloggable, boolean witherImmune) {
            this.resistance = resistance;
            this.waterloggable = waterloggable;
            this.witherImmune = witherImmune;
        }
    }
}

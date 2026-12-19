package com.sk89q.worldguard.bukkit;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.config.TerritoryNotificationSettings;
import com.sk89q.worldguard.config.TerritoryNotificationSettings.Notification;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.concurrent.atomic.AtomicBoolean;

final class TerritoryTracker {
    final Player player;
    final LocalPlayer localPlayer;
    final AtomicBoolean queued = new AtomicBoolean();
    volatile TerritoryNotificationSettings settings;
    org.bukkit.World world;
    BukkitWorldConfiguration worldConfig;
    ProtectedRegion region;
    Notification notification;
    Notification fixed;
    volatile TerritoryPresentation presentation;
    RegionManager cachedManager;
    org.bukkit.World cachedWorld;
    int cachedX;
    int cachedY;
    int cachedZ;
    ApplicableRegionSet cachedRegions;
    long cachedQueryRevision;
    long cachedStructureRevision;
    boolean initial = true;
    volatile boolean disabled;
    volatile boolean retry;
    int lastDispatchTick = -1;

    TerritoryTracker(Player player, LocalPlayer localPlayer) {
        this.player = player;
        this.localPlayer = localPlayer;
    }

    void cache(Location location, RegionManager manager, ApplicableRegionSet regions) {
        this.cachedManager = manager;
        this.cachedWorld = location.getWorld();
        this.cachedX = location.getBlockX();
        this.cachedY = location.getBlockY();
        this.cachedZ = location.getBlockZ();
        this.cachedQueryRevision = manager.getQueryRevision();
        this.cachedStructureRevision = ProtectedRegion.structureRevision();
        this.cachedRegions = regions;
    }

    void update(WorldGuardPlugin plugin, TerritoryNotificationSettings current, Location location) {
        org.bukkit.World world = location.getWorld();
        boolean changed = this.settings != current || this.world != world;
        boolean reloaded = this.settings != current && this.world == world;
        this.disabled = current == null || !current.appliesTo(world.getName());
        this.retry = false;
        if (changed) configure(plugin, current, world);
        if (this.disabled || !this.worldConfig.useRegions) {
            clear();
            return;
        }
        BukkitRegionContainer container = (BukkitRegionContainer) WorldGuard.getInstance()
                .getPlatform().getRegionContainer();
        RegionManager manager = container.get(world);
        if (manager == null) {
            this.retry = true;
            clear();
            return;
        }
        ProtectedRegion region = this.fixed == null ? selectRegion(location, manager) : null;
        if (!current.appliesTo(world.getName(), region)) {
            clear();
            return;
        }
        Notification notification = this.fixed == null
                ? current.notification(this.localPlayer, world.getName(), region) : this.fixed;
        present(plugin, current, world, region, notification, changed, reloaded);
    }

    private void present(WorldGuardPlugin plugin, TerritoryNotificationSettings current, org.bukkit.World world,
                         ProtectedRegion region, Notification notification, boolean changed, boolean reloaded) {
        if (!changed && this.notification == notification && this.region == region
                && this.presentation != null) return;
        clear();
        this.region = region;
        this.notification = notification;
        long now = System.nanoTime();
        TerritoryPresentation presentation = new TerritoryPresentation(notification,
                TerritoryPresentation.renderer(plugin.getMessages(), notification,
                        region == null ? ProtectedRegion.GLOBAL_REGION : region.getId(),
                        world.getName(), this.player.getName(), this.player), now);
        if (current.showOnJoin || !this.initial && !reloaded) presentation.show(this.player, now);
        this.presentation = presentation;
        this.initial = false;
    }

    private void configure(WorldGuardPlugin plugin, TerritoryNotificationSettings current, org.bukkit.World world) {
        this.world = world;
        this.fixed = null;
        if (!this.disabled) {
            this.worldConfig = plugin.getConfigManager().get(world);
            Notification fixed = current.fixedNotification(world.getName());
            if (fixed != null && !TerritoryPresentation.requiresRegion(plugin.getMessages(), fixed)) this.fixed = fixed;
        }
        this.settings = current;
    }

    private ProtectedRegion selectRegion(Location location, RegionManager manager) {
        BlockVector3 position = BukkitAdapter.asBlockVector(location);
        if (this.cachedManager != manager || this.cachedWorld != location.getWorld()
                || position.x() != this.cachedX || position.y() != this.cachedY || position.z() != this.cachedZ
                || this.cachedQueryRevision != manager.getQueryRevision()
                || this.cachedStructureRevision != ProtectedRegion.structureRevision()) {
            return manager.getHighestPriorityRegion(position);
        }
        return TerritoryNotifications.selectCachedRegion(this.cachedRegions, position, manager.getRegion(ProtectedRegion.GLOBAL_REGION));
    }

    void clear() {
        if (this.presentation != null) this.presentation.clear(this.player);
        this.presentation = null;
        this.cachedRegions = null;
        this.cachedManager = null;
        this.region = null;
        this.notification = null;
    }
}

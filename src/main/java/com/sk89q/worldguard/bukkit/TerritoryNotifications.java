package com.sk89q.worldguard.bukkit;

import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.bukkit.event.player.ProcessPlayerEvent;
import com.sk89q.worldguard.bukkit.util.Entities;
import com.sk89q.worldguard.config.TerritoryNotificationSettings;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;

final class TerritoryNotifications implements Listener {

    private final WorldGuardPlugin plugin;
    private final ConcurrentMap<UUID, TerritoryTracker> trackers = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<TerritoryTracker> pending = new ConcurrentLinkedQueue<>();
    private volatile TerritoryNotificationSettings settings;
    private Runnable cancelTimer;
    private int ticks;

    TerritoryNotifications(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    void load() {
        File file = new File(plugin.getDataFolder(), "territoryNotifications.yml");
        plugin.createDefaultConfiguration(file, "territoryNotifications.yml");
        YAMLProcessor config = new CommentedYamlProcessor(
                file, () -> plugin.getDefaultConfigurationResource("territoryNotifications.yml"), plugin.getLogger());
        try {
            BukkitConfigValidator.validateNoDuplicateKeys(plugin, file);
            config.load();
            settings = TerritoryNotificationSettings.read(config);
        } catch (IOException | YAMLException | IllegalArgumentException e) {
            settings = null;
            plugin.getLogger().log(Level.SEVERE, "@wglog:unableLoadTerritoryNotifications@", e);
        }
        if (cancelTimer != null) {
            for (Player player : Bukkit.getOnlinePlayers()) requestUpdate(player);
        }
    }

    void start() {
        if (cancelTimer != null) return;
        if (plugin.isFolia()) {
            var task = plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(
                    plugin, ignored -> tick(), 1, 1);
            cancelTimer = task::cancel;
        } else {
            var task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
            cancelTimer = task::cancel;
        }
        for (Player player : Bukkit.getOnlinePlayers()) requestUpdate(player);
    }

    void close() {
        if (cancelTimer != null) {
            cancelTimer.run();
            cancelTimer = null;
        }
        for (TerritoryTracker tracker : trackers.values()) tracker.clear();
        trackers.clear();
        pending.clear();
    }

    void requestUpdate(Player player) {
        TerritoryNotificationSettings current = settings;
        TerritoryTracker tracker = trackers.get(player.getUniqueId());
        if (tracker == null) {
            if (current == null || !current.appliesTo(player.getWorld().getName()) || Entities.isNPC(player)) return;
            tracker = trackers.computeIfAbsent(player.getUniqueId(),
                    ignored -> new TerritoryTracker(player, plugin.wrapPlayer(player)));
        } else if (tracker.disabled && tracker.settings == current && tracker.world == player.getWorld()) {
            return;
        } else if (tracker.fixed != null && tracker.presentation != null && tracker.settings == current
                && tracker.world == player.getWorld() && tracker.worldConfig.useRegions) {
            return;
        }
        if (tracker.queued.compareAndSet(false, true)) pending.offer(tracker);
    }

    void cacheRegions(Player player, Location location, RegionManager manager, ApplicableRegionSet regions) {
        TerritoryTracker tracker = trackers.get(player.getUniqueId());
        if (tracker == null || tracker.fixed != null || regions == null || regions.isVirtual()) return;
        tracker.cache(location, manager, regions);
    }

    private void tick() {
        TerritoryNotificationSettings current = settings;
        ticks = ticks == Integer.MAX_VALUE ? 1 : ticks + 1;
        int period = current == null ? 20 : current.updatePeriodTicks;
        boolean refresh = ticks % 20 == 0;
        if (ticks % period == 0) drain(refresh);
        if (refresh) {
            for (TerritoryTracker tracker : trackers.values()) {
                if (tracker.lastDispatchTick != ticks && (tracker.presentation != null && tracker.presentation.needsRefresh()
                        || tracker.settings != current || tracker.retry)) dispatch(tracker, false, true);
            }
        }
    }

    private void drain(boolean refresh) {
        int remaining = trackers.size();
        while (remaining-- > 0) {
            TerritoryTracker tracker = pending.poll();
            if (tracker == null) break;
            dispatch(tracker, true, refresh);
        }
    }

    private void dispatch(TerritoryTracker tracker, boolean update, boolean refresh) {
        tracker.lastDispatchTick = ticks;
        if (plugin.isFolia()) {
            tracker.player.getScheduler().run(plugin, ignored -> process(tracker, update, refresh),
                    () -> retire(tracker));
        } else {
            process(tracker, update, refresh);
        }
    }

    private void process(TerritoryTracker tracker, boolean update, boolean refresh) {
        Player player = tracker.player;
        if (!player.isOnline() || trackers.get(player.getUniqueId()) != tracker) return;
        if (refresh && Entities.isNPC(player)) {
            trackers.remove(player.getUniqueId(), tracker);
            pending.remove(tracker);
            tracker.clear();
            return;
        }
        if (update || tracker.settings != settings || tracker.retry) {
            tracker.queued.set(false);
            tracker.update(plugin, settings, player.getLocation());
        } else if (tracker.fixed != null && !tracker.worldConfig.useRegions) {
            tracker.clear();
        }
        if (refresh && tracker.presentation != null) tracker.presentation.refresh(player, System.nanoTime());
    }

    private void retire(TerritoryTracker tracker) {
        trackers.remove(tracker.player.getUniqueId(), tracker);
        pending.remove(tracker);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (event.getTo() != null) requestUpdate(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerProcess(ProcessPlayerEvent event) {
        requestUpdate(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        requestUpdate(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        TerritoryTracker tracker = trackers.remove(event.getPlayer().getUniqueId());
        if (tracker != null) {
            pending.remove(tracker);
            tracker.clear();
        }
    }

    static ProtectedRegion selectCachedRegion(ApplicableRegionSet regions, BlockVector3 position, ProtectedRegion global) {
        ProtectedRegion selected = null;
        for (ProtectedRegion candidate : regions) {
            if (!candidate.isPhysicalArea() || !candidate.contains(position)) continue;
            if (selected == null || candidate.getPriority() > selected.getPriority()
                    || candidate.getPriority() == selected.getPriority()
                    && candidate.getId().compareTo(selected.getId()) < 0) selected = candidate;
        }
        return selected == null ? global : selected;
    }
}

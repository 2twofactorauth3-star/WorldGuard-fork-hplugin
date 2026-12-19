package com.sk89q.worldguard.session.handler;

import com.sk89q.worldedit.util.Location;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.BukkitPlayer;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.RegionResultSet;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StringFlag;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import com.sk89q.worldguard.session.MoveType;
import com.sk89q.worldguard.session.Session;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

public class EntryCommandFlag extends Handler {
    public static final Factory FACTORY = new Factory();

    public static class Factory extends Handler.Factory<EntryCommandFlag> {
        @Override
        public EntryCommandFlag create(Session session) {
            return new EntryCommandFlag(session);
        }
    }

    private long revision;

    public EntryCommandFlag(Session session) {
        super(session);
    }

    @Override
    public void initialize(LocalPlayer player, Location current, ApplicableRegionSet set) {
        revision++;
    }

    @Override
    public void uninitialize(LocalPlayer player, Location current, ApplicableRegionSet set) {
        revision++;
    }

    @Override
    public boolean onCrossBoundary(LocalPlayer player, Location from, Location to, ApplicableRegionSet toSet,
                                   Set<ProtectedRegion> entered, Set<ProtectedRegion> exited, MoveType moveType) {
        boolean differentWorld = !from.getExtent().equals(to.getExtent());
        if (!differentWorld && entered.isEmpty() && exited.isEmpty()) return true;
        long expected = ++revision;
        ApplicableRegionSet fromSet = getSession().getLastApplicableRegionSet();
        List<Command> commands = List.of();
        if (fromSet != null && crossed(differentWorld, exited, fromSet)) {
            commands = collect(commands, player, from, fromSet, Flags.EXIT_COMMAND, false);
            commands = collect(commands, player, from, fromSet, Flags.EXIT_CONSOLE_COMMAND, true);
        }
        if (crossed(differentWorld, entered, toSet)) {
            commands = collect(commands, player, to, toSet, Flags.ENTRY_COMMAND, false);
            commands = collect(commands, player, to, toSet, Flags.ENTRY_CONSOLE_COMMAND, true);
        }
        if (!commands.isEmpty()) {
            List<Command> pending = commands;
            schedule(player, () -> runPending(player, to, toSet.getRegions(), pending, expected));
        }
        return true;
    }

    private static boolean crossed(boolean differentWorld, Set<ProtectedRegion> crossed, ApplicableRegionSet regions) {
        return differentWorld || !crossed.isEmpty() || regions.getRegions().isEmpty();
    }

    private static List<Command> collect(List<Command> commands, LocalPlayer player, Location source,
                                         ApplicableRegionSet regions, StringFlag flag, boolean console) {
        if (regions instanceof RegionResultSet result && !result.mayHaveFlag(flag)) return commands;
        String value = regions.queryValue(player, flag);
        if (value == null || value.isBlank()) return commands;
        String command = value.strip().replace("%player%", player.getName()).replace("{player}", player.getName());
        if (command.startsWith("/")) command = command.substring(1).stripLeading();
        if (!validCommand(command)) return commands;
        if (commands.isEmpty()) commands = new ArrayList<>(4);
        commands.add(new Command(source, flag, value, command, console));
        return commands;
    }

    private static boolean validCommand(String command) {
        return !command.isBlank() && command.indexOf('\n') < 0 && command.indexOf('\r') < 0;
    }

    private void runPending(LocalPlayer player, Location destination, Set<ProtectedRegion> expectedRegions,
                            List<Command> commands, long expected) {
        if (revision != expected || !player.getWorld().equals(destination.getExtent())) return;
        ApplicableRegionSet accepted = getSession().getLastApplicableRegionSet();
        if (accepted == null || !accepted.getRegions().equals(expectedRegions)) return;
        RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
        for (Command command : commands) {
            if (revision != expected || !player.getWorld().equals(destination.getExtent())) return;
            ApplicableRegionSet current = query.getApplicableRegions(player.getLocation());
            if (!current.getRegions().equals(expectedRegions)) return;
            ApplicableRegionSet source = query.getApplicableRegions(command.source);
            if (!command.value.equals(source.queryValue(player, command.flag))) continue;
            if (command.console) executeConsole(player, command.text);
            else execute(player, command.text);
        }
    }

    protected void schedule(LocalPlayer player, Runnable task) {
        if (!(player instanceof BukkitPlayer bukkitPlayer)) return;
        WorldGuardPlugin plugin = WorldGuardPlugin.inst();
        Player target = bukkitPlayer.getPlayer();
        Runnable guarded = () -> {
            if (plugin.isEnabled() && target.isOnline()) task.run();
        };
        if (plugin.isFolia()) {
            target.getScheduler().run(plugin, ignored -> guarded.run(), null);
        } else {
            plugin.getServer().getScheduler().runTask(plugin, guarded);
        }
    }

    protected void execute(LocalPlayer player, String command) {
        if (!(player instanceof BukkitPlayer bukkitPlayer)) return;
        WorldGuardPlugin plugin = WorldGuardPlugin.inst();
        Player target = bukkitPlayer.getPlayer();
        try {
            PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent(target, "/" + command);
            plugin.getServer().getPluginManager().callEvent(event);
            String message = event.getMessage();
            if (!event.isCancelled() && message.startsWith("/") && validCommand(message.substring(1))) {
                target.performCommand(message.substring(1));
            }
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "@wglog:entryCommandFailed@" + target.getName(), exception);
        }
    }

    protected void executeConsole(LocalPlayer player, String command) {
        WorldGuardPlugin plugin = WorldGuardPlugin.inst();
        String playerName = player.getName();
        Runnable task = () -> {
            if (!plugin.isEnabled()) return;
            try {
                var sender = plugin.getServer().getConsoleSender();
                ServerCommandEvent event = new ServerCommandEvent(sender, command);
                plugin.getServer().getPluginManager().callEvent(event);
                if (!event.isCancelled() && validCommand(event.getCommand())) {
                    plugin.getServer().dispatchCommand(sender, event.getCommand());
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.WARNING, "@wglog:entryCommandFailed@" + playerName, exception);
            }
        };
        if (plugin.isFolia()) plugin.getServer().getGlobalRegionScheduler().run(plugin, ignored -> task.run());
        else task.run();
    }

    private static final class Command {
        public final Location source;
        public final StringFlag flag;
        public final String value;
        public final String text;
        public final boolean console;

        private Command(Location source, StringFlag flag, String value, String text, boolean console) {
            this.source = source;
            this.flag = flag;
            this.value = value;
            this.text = text;
            this.console = console;
        }
    }
}

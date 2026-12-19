package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.MessageDefinitions.DeliveryMode;
import com.sk89q.worldguard.bukkit.util.MMSupport;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;

import static com.sk89q.worldguard.bukkit.BukkitMessages.*;

final class MessageDelivery {
    private static final int TITLE_DELIVERY = 1;
    private static final int ACTION_BAR_DELIVERY = 2;

    private MessageDelivery() {
    }

    static void send(BukkitMessages messages, CommandSender sender, String message,
                     Map<String, Replacement> replacements, Map<Player, Map<String, Long>> cooldowns,
                     int actionBarMultipleLinesMode) {
        if (sender == null || message == null || message.isEmpty()) return;
        List<Replacement> deliveries = findDeliveries(message, replacements);
        int deliveryModes = deliveryModes(deliveries);
        boolean title = (deliveryModes & TITLE_DELIVERY) != 0;
        boolean actionBar = (deliveryModes & ACTION_BAR_DELIVERY) != 0;
        List<String> lines = messages.render(message, title, sender instanceof Player player ? player : null);
        if (lines.isEmpty() || allEmpty(lines)) return;
        String actionBarLine = actionBar
                ? selectActionBarLine(lines, actionBarMultipleLinesMode)
                : null;
        if (actionBar && actionBarLine == null) return;
        if (sender instanceof Player player && isCoolingDown(player, deliveries, cooldowns)) return;

        if (title) {
            sendTitle(sender, lines);
            return;
        }
        if (actionBar) {
            sendActionBar(sender, actionBarLine);
            return;
        }
        MMSupport.send(sender, lines);
    }

    private static int deliveryModes(List<Replacement> deliveries) {
        int modes = 0;
        for (Replacement delivery : deliveries) {
            if (delivery.mode == DeliveryMode.TITLE) modes |= TITLE_DELIVERY;
            if (delivery.mode == DeliveryMode.ACTION_BAR) modes |= ACTION_BAR_DELIVERY;
            if (modes == (TITLE_DELIVERY | ACTION_BAR_DELIVERY)) break;
        }
        return modes;
    }

    private static void sendTitle(CommandSender sender, List<String> lines) {
        if (!(sender instanceof Player player)) return;
        Component titleLine = MMSupport.componentFor(player, lines.get(0));
        Component subtitleLine = lines.size() > 1
                ? MMSupport.componentFor(player, lines.get(1))
                : MMSupport.component("");
        player.showTitle(Title.title(titleLine, subtitleLine));
    }

    private static void sendActionBar(CommandSender sender, String line) {
        if (sender instanceof Player player) {
            player.sendActionBar(MMSupport.componentFor(player, line));
        } else {
            MMSupport.send(sender, List.of(line));
        }
    }

    static String selectActionBarLine(List<String> lines, int mode) {
        if (lines == null || lines.isEmpty()) return null;
        if (lines.size() == 1) return lines.get(0);
        if (mode == 1) return null;
        return lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
    }

    private static List<Replacement> findDeliveries(String input, Map<String, Replacement> available) {
        if (!input.contains("@wg:")) return List.of();
        Replacement first = null;
        List<Replacement> found = null;
        Matcher matcher = MessageRenderer.MESSAGE_TOKEN.matcher(input);
        while (matcher.find()) {
            Replacement replacement = available.get(matcher.group(1));
            if (replacement == null || replacement == first) continue;
            if (first == null) {
                first = replacement;
            } else {
                if (found == null) {
                    found = new ArrayList<>();
                    found.add(first);
                }
                if (!found.contains(replacement)) found.add(replacement);
            }
        }
        return found != null ? List.copyOf(found) : first == null ? List.of() : List.of(first);
    }

    private static boolean isCoolingDown(Player player, List<Replacement> deliveries,
                                         Map<Player, Map<String, Long>> cooldowns) {
        boolean hasCooldown = false;
        for (Replacement delivery : deliveries) {
            if (delivery.cooldownMillis > 0) {
                hasCooldown = true;
                break;
            }
        }
        if (!hasCooldown) return false;
        long now = System.nanoTime();
        synchronized (cooldowns) {
            Map<String, Long> playerCooldowns = cooldowns.computeIfAbsent(player, ignored -> new LinkedHashMap<>());
            for (Replacement delivery : deliveries) {
                if (delivery.cooldownMillis <= 0) continue;
                Long previous = playerCooldowns.get(delivery.key);
                long cooldownNanos = TimeUnit.MILLISECONDS.toNanos(delivery.cooldownMillis);
                if (previous != null && now - previous < cooldownNanos) return true;
            }
            for (Replacement delivery : deliveries) {
                if (delivery.cooldownMillis > 0) playerCooldowns.put(delivery.key, now);
            }
            return false;
        }
    }

    static boolean allEmpty(List<String> lines) {
        for (String line : lines) {
            if (!line.isEmpty()) return false;
        }
        return true;
    }
}

package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.util.MMSupport;
import com.sk89q.worldguard.config.TerritoryNotificationSettings.Notification;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

final class TerritoryPresentation {

    private static final long MIN_ACTION_BAR_REFRESH_NANOS = 500_000_000L;
    private static final boolean[] NO_DYNAMIC_MESSAGES = new boolean[0];
    private final Notification notification;
    private final Function<String, Component> renderer;
    private final boolean dynamicActionBar;
    private final boolean dynamicBossBar;
    private final boolean[] dynamicMessages;
    private final Component actionBar;
    private final BossBar bossBar;
    private final Title title;
    private final long titleDuration;
    private final List<Component> messages;
    private final long started;
    private long lastRepeat;
    private long lastActionBarElapsed;
    private long lastBossBarElapsed;
    private boolean messagesSent;
    private boolean actionBarVisible;
    private boolean bossBarVisible;
    private boolean titleVisible;
    private boolean shown;

    TerritoryPresentation(Notification notification, Function<String, Component> renderer, long now) {
        this.notification = notification;
        this.renderer = renderer;
        dynamicActionBar = notification.actionBar.enabled && dynamic(renderer, notification.actionBar.message);
        dynamicBossBar = notification.bossBar.enabled && dynamic(renderer, notification.bossBar.message);
        actionBar = notification.actionBar.enabled ? renderer.apply(notification.actionBar.message) : null;
        bossBar = notification.bossBar.enabled ? BossBar.bossBar(renderer.apply(notification.bossBar.message),
                notification.bossBarProgress, notification.bossBarColor, notification.bossBarOverlay) : null;
        title = notification.title.enabled ? Title.title(renderer.apply(notification.title.title),
                renderer.apply(notification.title.subtitle), notification.title.times) : null;
        titleDuration = title == null ? 0 : titleDuration(notification.title.times);
        List<Component> rendered = new ArrayList<>(notification.messages.size());
        dynamicMessages = notification.messages.isEmpty() ? NO_DYNAMIC_MESSAGES : new boolean[notification.messages.size()];
        for (int index = 0; index < notification.messages.size(); index++) {
            String line = notification.messages.get(index);
            rendered.add(renderer.apply(line));
            dynamicMessages[index] = dynamic(renderer, line);
        }
        messages = List.copyOf(rendered);
        started = now;
        lastRepeat = now;
    }

    static Function<String, Component> renderer(
            BukkitMessages messages, Notification notification, String region, String world, String player,
            CommandSender viewer) {
        String escapedRegion = MMSupport.escape(region);
        String escapedWorld = MMSupport.escape(world);
        String escapedPlayer = MMSupport.escape(player);
        boolean dynamicName = messages.containsPlaceholder(notification.name);
        Component name = dynamicName ? Component.empty()
                : messages.componentFor(viewer, placeholders(notification.name, escapedRegion, escapedWorld, escapedPlayer));
        return new Renderer() {
            @Override
            public Component apply(String text) {
                String value = placeholders(text, escapedRegion, escapedWorld, escapedPlayer);
                if (!value.contains("{name}")) return messages.componentFor(viewer, value);
                Component currentName = dynamicName
                        ? messages.componentFor(viewer, placeholders(notification.name, escapedRegion, escapedWorld, escapedPlayer)) : name;
                if (text.equals("{name}")) return currentName;
                return messages.componentFor(viewer, value.replace("{name}", "<wg_territory_name>"),
                        TagResolver.resolver("wg_territory_name", Tag.selfClosingInserting(currentName)));
            }

            @Override
            public boolean dynamic(String text) {
                return dynamicName && text.contains("{name}") || messages.containsPlaceholder(text);
            }
        };
    }

    private static boolean dynamic(Function<String, Component> renderer, String text) {
        return renderer instanceof Renderer contextual && contextual.dynamic(text);
    }

    private interface Renderer extends Function<String, Component> {
        boolean dynamic(String text);
    }

    static boolean requiresRegion(BukkitMessages messages, Notification notification) {
        if (notification.sound != null || notification.title.enabled || !notification.messages.isEmpty()) return true;
        if (notification.actionBar.enabled && notification.actionBar.durationNanos >= 0
                || notification.bossBar.enabled && notification.bossBar.durationNanos >= 0) return true;
        if (containsRegion(messages, notification.name)) return true;
        return notification.actionBar.enabled && containsRegion(messages, notification.actionBar.message)
                || notification.bossBar.enabled && containsRegion(messages, notification.bossBar.message);
    }

    private static boolean containsRegion(BukkitMessages messages, String text) {
        for (String line : messages.lines(text)) {
            if (line.contains("{region}")) return true;
        }
        return false;
    }

    private static String placeholders(String text, String region, String world, String player) {
        if (text.contains("{region}")) text = text.replace("{region}", region);
        if (text.contains("{world}")) text = text.replace("{world}", world);
        if (text.contains("{player}")) text = text.replace("{player}", player);
        return text;
    }

    void show(Audience audience, long now) {
        shown = true;
        if (notification.sound != null) audience.playSound(notification.sound);
        if (title != null) {
            audience.showTitle(title);
            titleVisible = true;
        }
        sendMessages(audience);
        refresh(audience, now);
    }

    void refresh(Audience audience, long now) {
        if (!shown) return;
        long elapsed = now - started;
        if (titleVisible && elapsed >= titleDuration) titleVisible = false;
        refreshActionBar(audience, elapsed);
        refreshBossBar(audience, elapsed);
        if (!messages.isEmpty() && notification.repeatNanos > 0 && now - lastRepeat >= notification.repeatNanos) {
            sendMessages(audience);
            lastRepeat = now;
        }
    }

    boolean needsRefresh() {
        return shown && (actionBarVisible || bossBarVisible && (dynamicBossBar || notification.bossBar.durationNanos >= 0)
                || titleVisible || !messages.isEmpty() && notification.repeatNanos > 0);
    }

    private void refreshActionBar(Audience audience, long elapsed) {
        if (actionBar == null) return;
        if (active(notification.actionBar.durationNanos, elapsed)) {
            if (!actionBarVisible || elapsed - lastActionBarElapsed >= MIN_ACTION_BAR_REFRESH_NANOS) {
                audience.sendActionBar(dynamicActionBar ? renderer.apply(notification.actionBar.message) : actionBar);
                lastActionBarElapsed = elapsed;
                actionBarVisible = true;
            }
        } else if (actionBarVisible) {
            audience.sendActionBar(Component.empty());
            actionBarVisible = false;
        }
    }

    private void refreshBossBar(Audience audience, long elapsed) {
        if (bossBar == null) return;
        boolean active = active(notification.bossBar.durationNanos, elapsed);
        if (active && dynamicBossBar && elapsed - lastBossBarElapsed >= MIN_ACTION_BAR_REFRESH_NANOS) {
            bossBar.name(renderer.apply(notification.bossBar.message));
            lastBossBarElapsed = elapsed;
        }
        if (active && !bossBarVisible) audience.showBossBar(bossBar);
        if (!active && bossBarVisible) audience.hideBossBar(bossBar);
        bossBarVisible = active;
    }

    void clear(Audience audience) {
        if (bossBarVisible) audience.hideBossBar(bossBar);
        if (actionBarVisible) audience.sendActionBar(Component.empty());
        if (titleVisible) audience.clearTitle();
        actionBarVisible = false;
        bossBarVisible = false;
        titleVisible = false;
        shown = false;
    }

    private void sendMessages(Audience audience) {
        for (int index = 0; index < messages.size(); index++) {
            audience.sendMessage(dynamicMessages[index] && messagesSent
                    ? renderer.apply(notification.messages.get(index)) : messages.get(index));
        }
        messagesSent = true;
    }

    private static boolean active(long duration, long elapsed) {
        return duration < 0 || elapsed < duration;
    }

    private static long titleDuration(Title.Times times) {
        double duration = (double) times.fadeIn().toNanos() + times.stay().toNanos() + times.fadeOut().toNanos();
        return (long) Math.min(duration, Long.MAX_VALUE);
    }
}

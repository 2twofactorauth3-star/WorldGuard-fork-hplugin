/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldguard.session;

import com.sk89q.worldedit.world.World;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.session.handler.EntryFlag;
import com.sk89q.worldguard.session.handler.EntryCommandFlag;
import com.sk89q.worldguard.session.handler.ExitFlag;
import com.sk89q.worldguard.session.handler.FarewellFlag;
import com.sk89q.worldguard.session.handler.FeedFlag;
import com.sk89q.worldguard.session.handler.GameModeFlag;
import com.sk89q.worldguard.session.handler.GreetingFlag;
import com.sk89q.worldguard.session.handler.Handler;
import com.sk89q.worldguard.session.handler.HealFlag;
import com.sk89q.worldguard.session.handler.NotifyEntryFlag;
import com.sk89q.worldguard.session.handler.NotifyExitFlag;
import com.sk89q.worldguard.session.handler.TimeLockFlag;
import com.sk89q.worldguard.session.handler.WeatherLockFlag;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiPredicate;
import java.util.logging.Level;

import static com.google.common.base.Preconditions.checkNotNull;

public abstract class AbstractSessionManager implements SessionManager {

    public static final int RUN_DELAY = 20;
    public static final long SESSION_LIFETIME = 10;
    private static final BiPredicate<World, LocalPlayer> BYPASS_PERMISSION_TEST =
            (world, player) -> player.hasPermission("worldguard.region.bypass." + world.getName());

    private final ConcurrentMap<UUID, Session> sessions = new ConcurrentHashMap<>();

    private boolean hasCustom = false;
    private final List<Handler.Factory<? extends Handler>> handlers = new LinkedList<>();

    private static final List<Handler.Factory<? extends Handler>> defaultHandlers = new LinkedList<>();

    static {
        Handler.Factory<?>[] factories = {
                HealFlag.FACTORY,
                FeedFlag.FACTORY,
                NotifyEntryFlag.FACTORY,
                NotifyExitFlag.FACTORY,
                EntryFlag.FACTORY,
                EntryCommandFlag.FACTORY,
                ExitFlag.FACTORY,
                FarewellFlag.FACTORY,
                GreetingFlag.FACTORY,
                GameModeFlag.FACTORY,
                TimeLockFlag.FACTORY,
                WeatherLockFlag.FACTORY
        };
        defaultHandlers.addAll(Arrays.asList(factories));
    }

    protected AbstractSessionManager() {
        handlers.addAll(defaultHandlers);
    }

    @Override
    public boolean customHandlersRegistered() {
        return hasCustom;
    }

    @Override
    public boolean registerHandler(Handler.Factory<? extends Handler> factory, @Nullable Handler.Factory<? extends Handler> after) {
        return registerHandler(factory, after, true);
    }

    public void registerTrackedHandler(Handler.Factory<? extends Handler> factory,
                                       @Nullable Handler.Factory<? extends Handler> after) {
        registerHandler(factory, after, false);
    }

    private boolean registerHandler(Handler.Factory<? extends Handler> factory,
                                    @Nullable Handler.Factory<? extends Handler> after,
                                    boolean custom) {
        if (factory == null) return false;
        if (custom) {
            hasCustom = true;
        }
        if (after == null) {
            handlers.add(factory);
        } else {
            int index = handlers.indexOf(after);
            if (index == -1) return false;

            handlers.add(index + 1, factory); // shifts "after" right one, and everything after "after" right one
        }
        return true;
    }

    @Override
    public boolean unregisterHandler(Handler.Factory<? extends Handler> factory) {
        if (defaultHandlers.contains(factory)) {
            WorldGuard.logger.log(Level.WARNING, "@wglog:logSomeoneIsUnregisteringADefaultWorldguard@"
                    + factory.getClass().getEnclosingClass().getName() + "@wglog:logThisMayCausePartsOfWorldguard@");
        }
        return handlers.remove(factory);
    }

    @Override
    public boolean hasBypass(LocalPlayer player, World world) {
        Session sess = getIfPresent(player);
        if (sess == null || sess.hasBypassDisabled()) {
            return false;
        }

        return sess.hasBypass(player, world, BYPASS_PERMISSION_TEST);
    }

    @Override
    public void resetState(LocalPlayer player) {
        checkNotNull(player, "player");
        @Nullable Session session = sessions.get(player.getUniqueId());
        if (session != null) {
            session.resetState(player);
        }
    }

    @Override
    @Nullable
    public Session getIfPresent(LocalPlayer player) {
        @Nullable Session session = sessions.get(player.getUniqueId());
        if (session != null) {
            session.ensureInitialized(player, this::initializeSession);
            return session;
        }
        return null;
    }

    @Override
    public Session get(LocalPlayer player) {
        Session session = sessions.computeIfAbsent(
                player.getUniqueId(), ignored -> new Session(this));
        session.ensureInitialized(player, this::initializeSession);
        return session;
    }

    public void remove(LocalPlayer player) {
        sessions.remove(player.getUniqueId());
    }

    @Override
    public Session createSession(LocalPlayer player) {
        return get(player);
    }

    protected void clearSessions() {
        sessions.clear();
    }

    private void initializeSession(Session session, LocalPlayer player) {
        session.registerFactories(handlers);
        session.initialize(player);
    }

    protected static final class CacheKey {
        public final WeakReference<LocalPlayer> playerRef;
        public final UUID uuid;

        CacheKey(LocalPlayer player) {
            playerRef = new WeakReference<>(player);
            uuid = player.getUniqueId();
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof CacheKey key && uuid.equals(key.uuid);
        }

        @Override
        public int hashCode() {
            return uuid.hashCode();
        }
    }

}

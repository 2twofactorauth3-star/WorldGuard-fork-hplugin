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

package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.blacklist.Blacklist;
import com.sk89q.worldguard.blacklist.BlacklistLoggerHandler;
import com.sk89q.worldguard.blacklist.logger.ConsoleHandler;
import com.sk89q.worldguard.blacklist.logger.FileHandler;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.logging.Level;
import static com.sk89q.worldguard.config.WorldConfiguration.log;

final class WorldBlacklist {
    private WorldBlacklist() {
    }

    static Blacklist load(BukkitWorldConfiguration world, File blacklistFile, String worldName) {
        try {
            Blacklist loaded = new Blacklist(world.getBoolean("blacklist.useAsWhitelist", false));
            loaded.load(blacklistFile);
            if (loaded.isEmpty() && !loaded.isWhitelist()) {
                return null;
            }
            BlacklistLoggerHandler logger = loaded.getLogger();
            if (world.getBoolean("blacklist.logging.console.enable", true)) {
                logger.addHandler(new ConsoleHandler(worldName, log));
            }
            if (world.getBoolean("blacklist.logging.file.enable", false)) {
                logger.addHandler(new FileHandler(
                        world.getString("blacklist.logging.file.path", "plugins/WorldGuard/logs/%Y-%m-%d.log"),
                        Math.max(1, world.getInt("blacklist.logging.file.openFiles", 10)),
                        worldName,
                        log));
            }
            return loaded;
        } catch (FileNotFoundException e) {
            log.log(Level.WARNING, "WorldGuard blacklist does not exist for world " + worldName);
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not load WorldGuard blacklist for world " + worldName, e);
        }
        return null;
    }
}

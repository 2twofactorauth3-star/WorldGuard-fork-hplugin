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


import java.util.List;
import java.util.Set;

final class WorldMechanics {
    private WorldMechanics() {
    }

    static void load(BukkitWorldConfiguration world) {
        world.noPhysicsGravelSetting = world.mechanic("physics.noPhysicsGravel");
        world.noPhysicsGravel = world.noPhysicsGravelSetting.enable;
        world.noPhysicsSandSetting = world.mechanic("physics.noPhysicsSand");
        world.noPhysicsSand = world.noPhysicsSandSetting.enable;
        world.allowPortalAnywhereSetting = world.mechanic("physics.allowPortalAnywhere");
        world.allowPortalAnywhere = world.allowPortalAnywhereSetting.enable;
        world.blockPistons = world.mechanic("physics.blockPistons");
        world.preventWaterDamageSetting = world.mechanic("physics.disableWaterDamageBlocks");
        world.preventWaterDamage = Set.copyOf(
                world.getStringList("physics.disableWaterDamageBlocks.blocks", List.of()));

        world.blockTNTExplosionsSetting = world.mechanic("ignition.blockTnt");
        world.blockTNTExplosions = world.blockTNTExplosionsSetting.enable;
        world.blockTNTBlockDamageSetting = world.mechanic("ignition.blockTntBlockDamage");
        world.blockTNTBlockDamage = world.blockTNTBlockDamageSetting.enable;
        world.blockProjectileTntIgnition = world.mechanic("ignition.blockProjectileTntIgnition", true, 2);
        world.blockExplosionItemDamage = world.mechanic("ignition.blockExplosionItemDamage", true, 3);
        world.blockLighterSetting = world.mechanic("ignition.blockLighter");
        world.blockLighter = world.blockLighterSetting.enable;

        world.preventLavaFireSetting = world.mechanic("fire.disableLavaFireSpread");
        world.preventLavaFire = world.preventLavaFireSetting.enable;
        world.disableFireSpreadSetting = world.mechanic("fire.disableAllFireSpread");
        world.disableFireSpread = world.disableFireSpreadSetting.enable;
        world.disableFireSpreadBlocksSetting = world.mechanic("fire.disableFireSpreadBlocks");
        world.disableFireSpreadBlocks = Set.copyOf(
                world.getStringList("fire.disableFireSpreadBlocks.blocks", List.of()));
        world.allowedLavaSpreadOverSetting = world.mechanic("fire.lavaSpreadBlocks");
        world.allowedLavaSpreadOver = Set.copyOf(
                world.getStringList("fire.lavaSpreadBlocks.blocks", List.of()));

        world.blockCreeperExplosionsSetting = world.mechanic("mobs.blockCreeperExplosions");
        world.blockCreeperExplosions = world.blockCreeperExplosionsSetting.enable;
        world.blockCreeperBlockDamageSetting = world.mechanic("mobs.blockCreeperBlockDamage");
        world.blockCreeperBlockDamage = world.blockCreeperBlockDamageSetting.enable;
        world.blockWitherExplosionsSetting = world.mechanic("mobs.blockWitherExplosions");
        world.blockWitherExplosions = world.blockWitherExplosionsSetting.enable;
        world.blockWitherBlockDamageSetting = world.mechanic("mobs.blockWitherBlockDamage");
        world.blockWitherBlockDamage = world.blockWitherBlockDamageSetting.enable;
        world.blockWitherSkullExplosionsSetting = world.mechanic("mobs.blockWitherSkullExplosions");
        world.blockWitherSkullExplosions = world.blockWitherSkullExplosionsSetting.enable;
        world.blockWitherSkullBlockDamageSetting = world.mechanic("mobs.blockWitherSkullBlockDamage");
        world.blockWitherSkullBlockDamage = world.blockWitherSkullBlockDamageSetting.enable;
        world.blockEnderDragonBlockDamageSetting = world.mechanic("mobs.blockEnderdragonBlockDamage");
        world.blockEnderDragonBlockDamage = world.blockEnderDragonBlockDamageSetting.enable;
        world.blockEnderDragonPortalCreationSetting = world.mechanic("mobs.blockEnderdragonPortalCreation");
        world.blockEnderDragonPortalCreation = world.blockEnderDragonPortalCreationSetting.enable;
        world.blockFireballExplosionsSetting = world.mechanic("mobs.blockFireballExplosions");
        world.blockFireballExplosions = world.blockFireballExplosionsSetting.enable;
        world.blockFireballBlockDamageSetting = world.mechanic("mobs.blockFireballBlockDamage");
        world.blockFireballBlockDamage = world.blockFireballBlockDamageSetting.enable;
        world.blockWindChargeExplosionsSetting = world.mechanic("mobs.blockWindchargeExplosions");
        world.blockWindChargeExplosions = world.blockWindChargeExplosionsSetting.enable;
        world.disableEndermanGriefingSetting = world.mechanic("mobs.disableEndermanGriefing");
        world.disableEndermanGriefing = world.disableEndermanGriefingSetting.enable;
        world.disableSnowmanTrailsSetting = world.mechanic("mobs.disableSnowmanTrails");
        world.disableSnowmanTrails = world.disableSnowmanTrailsSetting.enable;
        world.blockEntityPaintingDestroySetting = world.mechanic("mobs.blockPaintingDestroy");
        world.blockEntityPaintingDestroy = world.blockEntityPaintingDestroySetting.enable;
        world.blockEntityItemFrameDestroySetting = world.mechanic("mobs.blockItemFrameDestroy");
        world.blockEntityItemFrameDestroy = world.blockEntityItemFrameDestroySetting.enable;
        world.blockEntityArmorStandDestroySetting = world.mechanic("mobs.blockArmorStandDestroy");
        world.blockEntityArmorStandDestroy = world.blockEntityArmorStandDestroySetting.enable;
        world.blockGroundSlimesSetting = world.mechanic("mobs.blockAboveGroundSlimes");
        world.blockGroundSlimes = world.blockGroundSlimesSetting.enable;
        world.blockOtherExplosionsSetting = world.mechanic("mobs.blockOtherExplosions");
        world.blockOtherExplosions = world.blockOtherExplosionsSetting.enable;
        world.blockZombieDoorDestructionSetting = world.mechanic("mobs.blockZombieDoorDestruction");
        world.blockZombieDoorDestruction = world.blockZombieDoorDestructionSetting.enable;
        world.blockEntityVehicleEntrySetting = world.mechanic("mobs.blockVehicleEntry");
        world.blockEntityVehicleEntry = world.blockEntityVehicleEntrySetting.enable;
        world.blockPluginSpawning = world.getBoolean("mobs.blockPluginSpawning", true);
    }
}

/*
 * Copyright 2026 chaevsfe
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.patryk3211.powergrid.network;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class PacketChecks {
    public static final double MAX_INTERACTION_DISTANCE_SQUARED = 64 * 64;

    private PacketChecks() {
    }

    public static boolean canInteract(Player player, BlockPos pos) {
        if(player == null)
            return false;
        var level = player.level();
        if(!level.isLoaded(pos))
            return false;
        if(player.distanceToSqr(Vec3.atCenterOf(pos)) > MAX_INTERACTION_DISTANCE_SQUARED)
            return false;
        return player.mayInteract(level, pos);
    }

    public static boolean canEdit(Player player, BlockPos pos) {
        if(!canInteract(player, pos))
            return false;
        return mayEdit(player, pos);
    }

    public static boolean mayEdit(Player player, BlockPos pos) {
        if(player == null || player.isSpectator() || !player.mayBuild())
            return false;
        return player.level().mayInteract(player, pos);
    }

    public static boolean mayEditHeldItem(Player player) {
        return player != null && !player.isSpectator();
    }

    public static boolean inReach(Player player, Entity entity) {
        return player != null && entity.getBoundingBox().distanceToSqr(player.position()) <= MAX_INTERACTION_DISTANCE_SQUARED;
    }
}

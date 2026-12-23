/*
 * Copyright 2025 patryk3211
 * Modified 2026 by chaevsfe for the unofficial Fabric 1.20.1 port.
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
package org.patryk3211.powergrid.equipment.portablebattery.fabric;

import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.patryk3211.powergrid.equipment.portablebattery.BatteryUtils;
import team.reborn.energy.api.EnergyStorage;

public class PortableBatteryItemImpl {
    public static void tryTransferPower(ItemStack heldStack, ItemStack batteryStack, Player player) {
        var heldEnergy = EnergyStorage.ITEM.find(heldStack, ContainerItemContext.ofPlayerHand(player, InteractionHand.MAIN_HAND));
        if(heldEnergy == null || !heldEnergy.supportsInsertion())
            return;

        long maxEnergyDrain = heldEnergy.getCapacity() - heldEnergy.getAmount();
        if(maxEnergyDrain < 1)
            return;

        long energyDrain;
        try(Transaction simulation = Transaction.openOuter()) {
            energyDrain = heldEnergy.insert(Math.min(maxEnergyDrain, Integer.MAX_VALUE), simulation);
        }
        if(!player.getAbilities().instabuild)
            energyDrain = Math.min(energyDrain, BatteryUtils.getCurrentCharge(batteryStack));
        if(energyDrain <= 0)
            return;

        float available = BatteryUtils.drawEnergy(player, (int) energyDrain);
        if(available <= 0)
            return;

        try(Transaction transaction = Transaction.openOuter()) {
            heldEnergy.insert((long) (available * energyDrain), transaction);
            transaction.commit();
        }
    }
}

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
package org.patryk3211.powergrid.electricity.electromagnet.fabric;

import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.item.base.SingleStackStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.world.item.ItemStack;
import team.reborn.energy.api.EnergyStorage;

public class ElectromagnetBlockEntityImpl {
    public static int tryTransferPower(ItemStack item, int power, boolean simulate) {
        if(item.isEmpty() || power <= 0)
            return 0;
        var held = new ItemStack[] { item.copy() };
        var slot = new SingleStackStorage() {
            @Override
            protected ItemStack getStack() {
                return held[0];
            }

            @Override
            protected void setStack(ItemStack stack) {
                held[0] = stack;
            }
        };
        var context = ContainerItemContext.ofSingleSlot(slot);
        var itemEnergy = EnergyStorage.ITEM.find(item, context);
        if(itemEnergy == null || !itemEnergy.supportsInsertion())
            return 0;
        try(Transaction transaction = Transaction.openOuter()) {
            long toTransfer = power;
            long moved;
            do {
                moved = itemEnergy.insert(toTransfer, transaction);
                toTransfer -= moved;
            } while(!simulate && moved != 0 && toTransfer > 0);
            if(!simulate) {
                transaction.commit();
                var result = held[0];
                if(result.is(item.getItem())) {
                    item.setTag(result.getTag());
                    item.setCount(result.getCount());
                }
            }
            return (int) (power - toTransfer);
        }
    }
}

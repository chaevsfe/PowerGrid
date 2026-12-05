/*
 * Copyright 2025 patryk3211
 * Modified 2026 by chaevsfe for the unofficial Fabric / Create Fly 26.2 port.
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
package org.patryk3211.powergrid.mixin;

import com.zurrtum.create.content.kinetics.belt.BeltHelper;
import com.zurrtum.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour;
import com.zurrtum.create.content.kinetics.belt.transport.TransportedItemStack;
import com.zurrtum.create.content.kinetics.mechanicalArm.AllArmInteractionPointTypes;
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.circuits.circuitboard.IncompleteCircuitItem;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(ArmInteractionPoint.class)
public abstract class ArmInteractionPointMixin {
    @Shadow protected abstract Container getHandler(ArmBlockEntity blockEntity);

    @Shadow public abstract Level getLevel();

    @Shadow public abstract BlockPos getPos();

    @Unique
    private static ItemStack powerGrid$consumeOne(ItemStack stack) {
        return stack.getCount() <= 1 ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - 1);
    }

    @Unique
    @Nullable
    private Boolean powerGrid$handleDepot(ArmBlockEntity blockEntity, ItemStack stack, boolean simulate) {
        var handler = getHandler(blockEntity);
        if(handler == null)
            return null;
        for(int slot = 0; slot < handler.getContainerSize(); ++slot) {
            var circuit = handler.getItem(slot);
            if(!ModdedItems.INCOMPLETE_CIRCUIT.isIn(circuit))
                continue;
            var newCircuit = IncompleteCircuitItem.insert(getLevel(), circuit, stack);
            if(newCircuit == null)
                return false;
            if(!simulate) {
                handler.setItem(slot, newCircuit);
                handler.setChanged();
            }
            return true;
        }
        return null;
    }

    @Unique
    @Nullable
    private Boolean powerGrid$handleBelt(ItemStack stack, boolean simulate) {
        var beltBE = BeltHelper.getSegmentBE(getLevel(), getPos());
        if(beltBE == null)
            return null;
        var transport = beltBE.getBehaviour(TransportedItemStackHandlerBehaviour.TYPE);
        if(transport == null)
            return null;
        var found = new MutableBoolean(false);
        var inserted = new MutableBoolean(false);
        transport.handleCenteredProcessingOnAllItems(0.05f, tis -> {
            if(found.isTrue() || !ModdedItems.INCOMPLETE_CIRCUIT.isIn(tis.stack))
                return TransportedItemStackHandlerBehaviour.TransportedResult.doNothing();
            found.setTrue();
            var newCircuit = IncompleteCircuitItem.insert(getLevel(), tis.stack, stack);
            if(newCircuit == null)
                return TransportedItemStackHandlerBehaviour.TransportedResult.doNothing();
            inserted.setTrue();
            if(simulate)
                return TransportedItemStackHandlerBehaviour.TransportedResult.doNothing();
            var result = new TransportedItemStack(newCircuit);
            result.lockedExternally = ModdedItems.INCOMPLETE_CIRCUIT.isIn(newCircuit);
            return TransportedItemStackHandlerBehaviour.TransportedResult.convertToAndLeaveHeld(List.of(), result);
        });
        if(found.isFalse())
            return null;
        return inserted.isTrue();
    }

    @Unique
    @Nullable
    private Boolean powerGrid$assembleCircuit(ArmBlockEntity blockEntity, ItemStack stack, boolean simulate) {
        var level = getLevel();
        if(level == null || level.isClientSide() || stack.isEmpty())
            return null;
        if((Object) this instanceof AllArmInteractionPointTypes.BeltPoint)
            return powerGrid$handleBelt(stack, simulate);
        if((Object) this instanceof AllArmInteractionPointTypes.DepotPoint)
            return powerGrid$handleDepot(blockEntity, stack, simulate);
        return null;
    }

    @Unique
    private void powerGrid$insertStack(ArmBlockEntity blockEntity, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        var accepted = powerGrid$assembleCircuit(blockEntity, stack, simulate);
        if(accepted != null)
            cir.setReturnValue(accepted ? powerGrid$consumeOne(stack) : stack);
    }

    @Unique
    private void powerGrid$insertCount(ArmBlockEntity blockEntity, ItemStack stack, int limit, boolean simulate, CallbackInfoReturnable<Integer> cir) {
        var accepted = powerGrid$assembleCircuit(blockEntity, stack, simulate || limit <= 0);
        if(accepted != null)
            cir.setReturnValue(accepted && limit > 0 ? 1 : 0);
    }

    @Group(name = "powergrid_arm_count_space", min = 1)
    @Inject(
            method = "insert(Lcom/zurrtum/create/content/kinetics/mechanicalArm/ArmBlockEntity;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"),
            cancellable = true,
            expect = 0
    )
    private void powerGrid$simulateAssembleCircuit(ArmBlockEntity blockEntity, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if(simulate)
            powerGrid$insertStack(blockEntity, stack, true, cir);
    }

    @Group(name = "powergrid_arm_insert", min = 1)
    @Inject(
            method = "insert(Lcom/zurrtum/create/content/kinetics/mechanicalArm/ArmBlockEntity;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"),
            cancellable = true,
            expect = 0
    )
    private void powerGrid$insertAssembleCircuit(ArmBlockEntity blockEntity, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if(!simulate)
            powerGrid$insertStack(blockEntity, stack, false, cir);
    }

    @Group(name = "powergrid_arm_count_space", min = 1)
    @Inject(
            method = "countSpace(Lcom/zurrtum/create/content/kinetics/mechanicalArm/ArmBlockEntity;Lnet/minecraft/world/item/ItemStack;I)I",
            at = @At("HEAD"),
            cancellable = true,
            expect = 0
    )
    private void powerGrid$countSpaceAssembleCircuit(ArmBlockEntity blockEntity, ItemStack stack, int limit, CallbackInfoReturnable<Integer> cir) {
        powerGrid$insertCount(blockEntity, stack, limit, true, cir);
    }

    @Group(name = "powergrid_arm_insert", min = 1)
    @Inject(
            method = "insert(Lcom/zurrtum/create/content/kinetics/mechanicalArm/ArmBlockEntity;Lnet/minecraft/world/item/ItemStack;I)I",
            at = @At("HEAD"),
            cancellable = true,
            expect = 0
    )
    private void powerGrid$insertCountAssembleCircuit(ArmBlockEntity blockEntity, ItemStack stack, int limit, CallbackInfoReturnable<Integer> cir) {
        powerGrid$insertCount(blockEntity, stack, limit, false, cir);
    }
}

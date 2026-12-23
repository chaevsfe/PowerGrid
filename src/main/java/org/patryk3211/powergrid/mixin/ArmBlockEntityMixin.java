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
import com.zurrtum.create.content.kinetics.mechanicalArm.AllArmInteractionPointTypes;
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ArmBlockEntity.class)
public abstract class ArmBlockEntityMixin {
    @Shadow
    public List<ArmInteractionPoint> outputs;

    @Inject(
            method = "tick()V",
            at = @At(
                    value = "INVOKE",
                    shift = At.Shift.AFTER,
                    target = "Lcom/zurrtum/create/content/kinetics/mechanicalArm/ArmBlockEntity;tickMovementProgress()Z"
            )
    )
    private void powerGrid$tickLockCircuitOnBelt(CallbackInfo ci) {
        for(var point : outputs) {
            if(!(point instanceof AllArmInteractionPointTypes.BeltPoint))
                continue;
            var beltBE = BeltHelper.getSegmentBE(point.getLevel(), point.getPos());
            if(beltBE == null)
                continue;
            var transport = beltBE.getBehaviour(TransportedItemStackHandlerBehaviour.TYPE);
            if(transport == null)
                continue;
            var found = new MutableBoolean(false);
            transport.handleCenteredProcessingOnAllItems(0.05f, tis -> {
                if(found.isFalse() && ModdedItems.INCOMPLETE_CIRCUIT.isIn(tis.stack)) {
                    found.setTrue();
                    tis.lockedExternally = true;
                }
                return TransportedItemStackHandlerBehaviour.TransportedResult.doNothing();
            });
        }
    }
}

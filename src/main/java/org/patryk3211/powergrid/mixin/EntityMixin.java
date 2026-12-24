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

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.zurrtum.create.AllItems;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.patryk3211.powergrid.collections.ModdedConfigs;
import org.patryk3211.powergrid.collections.ModdedFluids;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityMixin {
    @WrapOperation(
            method = "updateSwimming",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;is(Lnet/minecraft/tags/TagKey;)Z")
    )
    private boolean powerGrid$swimInAcid(FluidState state, TagKey<Fluid> tag, Operation<Boolean> original) {
        return original.call(state, tag) || ModdedFluids.isAcid(state.getType());
    }

    @Inject(
            method = "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void powerGrid$onLightningStrike(ServerLevel world, LightningBolt lightning, CallbackInfo ci) {
        if((Object) this instanceof ItemEntity item) {
            var stack = item.getItem();
            if(stack.is(AllItems.ANDESITE_ALLOY.asItem())) {
                var r = world.getRandom();
                if(r.nextFloat() < ModdedConfigs.server().recipes.lightningMagnetizationChance.getF()) {
                    // Success
                    var magnetItemEntity = new ItemEntity(world, item.getX(), item.getY(), item.getZ(), ModdedItems.MAGNET.asStack());
                    magnetItemEntity.setDeltaMovement(
                            (r.nextFloat() - 0.5f) * 0.1f,
                            r.nextFloat() * 0.1f + 0.1f,
                            (r.nextFloat() - 0.5f) * 0.1f
                    );
                    magnetItemEntity.setDefaultPickUpDelay();
                    world.addFreshEntity(magnetItemEntity);

                    stack.shrink(1);
                    if(stack.isEmpty())
                        item.discard();
                }
                ci.cancel();
            } else if(stack.is(ModdedItems.MAGNET.get())) {
                // Don't damage magnet item
                ci.cancel();
            }
        }
    }
}

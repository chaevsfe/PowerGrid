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
package org.patryk3211.powergrid.collections.fabric;

import com.tterrag.registrate.fabric.SimpleFlowableFluid;
import com.tterrag.registrate.util.entry.FluidEntry;
import dev.architectury.utils.Env;
import dev.architectury.utils.EnvExecutor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.fabricmc.fabric.api.client.render.fluid.v1.SimpleFluidRenderHandler;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributeHandler;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import org.patryk3211.powergrid.PowerGrid;
import org.patryk3211.powergrid.collections.ModdedDamageTypes;

import static org.patryk3211.powergrid.PowerGrid.REGISTRATE;

public class ModdedFluidsImpl {
    public static final FluidEntry<SimpleFlowableFluid.Flowing> ACID =
            REGISTRATE.fluid("acid", PowerGrid.asResource("block/acid_still"), PowerGrid.asResource("block/acid_flow"))
                    .lang("Blazing Acid")
                    .renderType(() -> RenderType::translucent)
                    .tag(TagKey.create(Registries.FLUID, PowerGrid.asResource("acid")), FluidTags.WATER)
                    .source(SimpleFlowableFluid.Source::new)
                    .fluidAttributes(() -> new FluidVariantAttributeHandler() { })
                    .block1(AcidBlock::new)
                        .build()
                    .bucket()
                        .lang("Blazing Acid Bucket")
                        .build()
                    .onRegisterAfter(Registries.FLUID, flowing -> EnvExecutor.runInEnv(Env.CLIENT, () -> () -> registerFluidRenderer(flowing)))
                    .register();

    @Environment(EnvType.CLIENT)
    private static void registerFluidRenderer(SimpleFlowableFluid.Flowing fluid) {
        var handler = new SimpleFluidRenderHandler(PowerGrid.asResource("block/acid_still"), PowerGrid.asResource("block/acid_flow"));
        FluidRenderHandlerRegistry.INSTANCE.register(fluid.getSource(), fluid.getFlowing(), handler);
    }

    public static Fluid acid() {
        return ACID.getSource().getSource();
    }

    public static Fluid acidFlowing() {
        return ACID.getSource().getFlowing();
    }

    public static void platformInit() {

    }

    public static class AcidBlock extends LiquidBlock {
        public AcidBlock(FlowingFluid fluid, Properties properties) {
            super(fluid, properties);
        }

        @Override
        public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
            super.entityInside(state, level, pos, entity);
            if(level.isClientSide || !(entity instanceof LivingEntity living))
                return;
            if(level.random.nextInt(15) >= 10)
                living.hurt(ModdedDamageTypes.ACID.simpleDamageSource(level), 2);
        }
    }
}

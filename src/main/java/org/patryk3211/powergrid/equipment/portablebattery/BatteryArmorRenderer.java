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
package org.patryk3211.powergrid.equipment.portablebattery;

import com.mojang.blaze3d.vertex.PoseStack;
import com.zurrtum.create.client.catnip.render.CachedBuffers;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import org.patryk3211.powergrid.electricity.base.HorizontalElectricBlock;

@Environment(EnvType.CLIENT)
public class BatteryArmorRenderer extends RenderLayer<HumanoidRenderState, HumanoidModel<HumanoidRenderState>> {
    public BatteryArmorRenderer(RenderLayerParent<HumanoidRenderState, HumanoidModel<HumanoidRenderState>> parent) {
        super(parent);
    }

    @SuppressWarnings("unchecked")
    public static void register() {
        LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if(renderer.getModel() instanceof HumanoidModel<?>)
                helper.register(new BatteryArmorRenderer(
                        (RenderLayerParent<HumanoidRenderState, HumanoidModel<HumanoidRenderState>>) (Object) renderer));
        });
    }

    @Override
    public void submit(PoseStack matrices, SubmitNodeCollector submitter, int light, HumanoidRenderState state,
                       float yRot, float xRot) {
        if(state.pose == Pose.SLEEPING)
            return;

        if(!(state.chestEquipment.getItem() instanceof PortableBatteryItem item))
            return;

        var renderedState = item.getBlock().defaultBlockState()
                .setValue(HorizontalElectricBlock.HORIZONTAL_FACING, Direction.NORTH);
        var battery = CachedBuffers.block(renderedState);

        matrices.pushPose();

        getParentModel().body.translateAndRotate(matrices);
        matrices.translate(-1 / 2f, 10 / 16f, 1f);
        matrices.scale(1, -1, -1);

        battery.disableDiffuse()
                .light(light)
                .extractRenderState()
                .submit(Sheets.cutoutBlockItemSheet(), matrices, submitter);

        matrices.popPose();
    }
}

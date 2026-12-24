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
package org.patryk3211.powergrid.electricity.wire;

import org.patryk3211.powergrid.compat.sable.SableCompanion;
import com.zurrtum.create.catnip.math.VecHelper;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import com.zurrtum.create.catnip.data.Pair;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.patryk3211.powergrid.collections.ModdedDataComponents;
import org.patryk3211.powergrid.collections.ModdedKeys;
import org.patryk3211.powergrid.collections.ModdedPackets;
import org.patryk3211.powergrid.electricity.wire.powercord.CordEntity;
import org.patryk3211.powergrid.network.packets.AlternatePlacementStatusC2SPacket;
import org.patryk3211.powergrid.network.packets.BlockWireAttachC2SPacket;
import org.patryk3211.powergrid.network.packets.BlockWireCutC2SPacket;
import org.patryk3211.powergrid.network.packets.CordDetachC2SPacket;
import org.patryk3211.powergrid.utility.Lang;

@Environment(EnvType.CLIENT)
public class ClientWireInteractions {
    private static BlockWireEntity currentEntity = null;
    private static int firstSegmentIndex;
    private static int firstSegmentPoint;

    private static final RandomSource r = RandomSource.create();

    private static boolean alternatePlacementStatus = false;
    private static LocalPlayer alternatePlacementPlayer = null;

    public static void clientTick() {
        var mc = Minecraft.getInstance();
        var target = mc.hitResult;
        if(target == null || target.getType() != HitResult.Type.ENTITY)
            return;
        var entityHit = (EntityHitResult) target;
        if(currentEntity != entityHit.getEntity())
            return;

        var segment = getSegment(currentEntity, target.getLocation());
        if(segment != null) {
            int index1, index2, point1, point2;
            if(segment.getFirst() < firstSegmentIndex) {
                index1 = segment.getFirst();
                point1 = segment.getSecond();
                index2 = firstSegmentIndex;
                point2 = firstSegmentPoint;
            } else {
                index1 = firstSegmentIndex;
                index2 = segment.getFirst();
                if(index1 == index2 && segment.getSecond() < firstSegmentPoint) {
                    point1 = segment.getSecond();
                    point2 = firstSegmentPoint;
                } else {
                    point1 = firstSegmentPoint;
                    point2 = segment.getSecond();
                }
            }
            index1 = Mth.clamp(index1, 0, currentEntity.segments.size() - 1);
            index2 = Mth.clamp(index2, 0, currentEntity.segments.size() - 1);
            for(int i = index1; i <= index2; ++i) {
                var wireSegment = currentEntity.segments.get(i);
                Vec3 start = wireSegment.start, end = wireSegment.start.add(wireSegment.vector());
                if(i == index1) {
                    start = wireSegment.start.relative(wireSegment.direction, point1 / 16f);
                }
                if(i == index2) {
                    end = wireSegment.start.relative(wireSegment.direction, point2 / 16f);
                }
                var pos = VecHelper.lerp(r.nextFloat(), start, end).offsetRandom(r, 1 / 16f);
                mc.level.addAlwaysVisibleParticle(new DustParticleOptions(0xFF8080, 0.5f),
                        pos.x, pos.y, pos.z, 0, 0, 0);
            }
        }
    }

    private static Pair<Integer, Integer> getSegment(BlockWireEntity entity, Vec3 hitPos) {
        var localPos = hitPos.subtract(entity.position());
        var thickness = entity.getWireEntry().wireThickness();
        // Bounding boxes haven't been baked.
        if(entity.segments.size() != entity.boundingBoxes.size())
            return null;
        for(int i = 0; i < entity.boundingBoxes.size(); ++i) {
            var bb = entity.boundingBoxes.get(i);
            // Test with slightly larger bounding boxes.
            if(bb.inflate(thickness * 0.2f).contains(localPos)) {
                // Found segment containing hit pos.
                var segment = entity.segments.get(i);
                int segmentPoint = switch(segment.direction.getAxis()) {
                    case X -> (int) Math.round(Math.abs(segment.start.x - hitPos.x) * 16);
                    case Y -> (int) Math.round(Math.abs(segment.start.y - hitPos.y) * 16);
                    case Z -> (int) Math.round(Math.abs(segment.start.z - hitPos.z) * 16);
                };
                if(segmentPoint < 0)
                    segmentPoint = 0;
                else if(segmentPoint > segment.gridLength)
                    segmentPoint = segment.gridLength;
                return Pair.of(i, segmentPoint);
            }
        }
        return null;
    }

    public static InteractionResult segmentCut(BlockWireEntity entity) {
        var mc = Minecraft.getInstance();
        var target = mc.hitResult;
        if(target.getType() != HitResult.Type.ENTITY)
            return InteractionResult.FAIL;

        if(currentEntity != entity) {
            // First cut.
            var hitPos = target.getLocation();
            var segment = getSegment(entity, hitPos);
            if(segment != null) {
                firstSegmentIndex = segment.getFirst();
                firstSegmentPoint = segment.getSecond();
                currentEntity = entity;
            }
            return InteractionResult.CONSUME;
        } else {
            var secondSegment = getSegment(entity, target.getLocation());
            if(secondSegment != null) {
                ModdedPackets.sendToServer(new BlockWireCutC2SPacket(entity, firstSegmentIndex, firstSegmentPoint, secondSegment.getFirst(), secondSegment.getSecond()));
                currentEntity = null;
                return InteractionResult.SUCCESS;
            }
        }

        return InteractionResult.FAIL;
    }

    public static boolean cutClearCheck(Minecraft client) {
        var stack = client.player.getMainHandItem();
        if(!stack.is(ModdedItems.WIRE_CUTTER.get()))
            return false;
        if(!client.player.isShiftKeyDown())
            return false;
        if(currentEntity != null) {
            client.player.sendOverlayMessage(Lang.translateDirect("message.cut_reset"));
            client.player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            client.player.connection.send(ServerboundPunchPacket.INSTANCE);
            currentEntity = null;
        }
        return true;
    }

    public static InteractionResult attachWire(BlockWireEntity entity) {
        var mc = Minecraft.getInstance();
        var target = mc.hitResult;
        if(target.getType() != HitResult.Type.ENTITY)
            return InteractionResult.FAIL;
        var stack = mc.player.getItemInHand(InteractionHand.MAIN_HAND);
        if(entity.getItem() != stack.getItem()) {
            mc.player.sendOverlayMessage(Lang.translate("message.connection_incorrect_wire_type").style(ChatFormatting.RED).component());
            return InteractionResult.FAIL;
        }

        var existingEndpoint = stack.getOrDefault(ModdedDataComponents.CONNECTION_DATA, WireConnection.EMPTY).endpoint();
        if(existingEndpoint != null && existingEndpoint.getSubLevel(mc.level) != SableCompanion.INSTANCE.getContaining(entity)) {
            mc.player.sendOverlayMessage(Lang.translate("message.connection_failed").style(ChatFormatting.RED).component());
            return InteractionResult.FAIL;
        }

        var hitPos = target.getLocation();
        var segment = getSegment(entity, hitPos);
        if(segment == null)
            return InteractionResult.FAIL;

        ModdedPackets.sendToServer(new BlockWireAttachC2SPacket(entity, segment.getFirst(), segment.getSecond()));
        return InteractionResult.SUCCESS;
    }

    public static void alternatePlacementCheck(Minecraft client) {
        if(client.player == null || client.level == null) {
            alternatePlacementPlayer = null;
            alternatePlacementStatus = false;
            return;
        }
        var stack = client.player.getMainHandItem();
        boolean status = ModdedKeys.ALTERNATE_WIRE_PLACEMENT.isPressed()
                && stack.has(ModdedDataComponents.CONNECTION_DATA)
                && IWire.isWire(client.level, stack.getItem());
        if(status == alternatePlacementStatus && client.player == alternatePlacementPlayer)
            return;
        alternatePlacementPlayer = client.player;
        alternatePlacementStatus = status;
        ModdedPackets.sendToServer(new AlternatePlacementStatusC2SPacket(status));
    }

    public static InteractionResult cordInteraction(CordEntity entity) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if(!player.getMainHandItem().isEmpty() && player.getMainHandItem().getItem() != entity.getItem())
            return InteractionResult.PASS;
        var target = mc.hitResult;
        if(target == null || target.getType() != HitResult.Type.ENTITY)
            return InteractionResult.FAIL;
        var hitPos = target.getLocation();
        var level = mc.level;
        if(entity.endpoint1 == null || entity.endpoint2 == null)
            return InteractionResult.FAIL;
        if(entity.endpoint1.type() == WireEndpointType.SOCKET
                && hitPos.distanceToSqr(entity.endpoint1.getExactPosition(level)) < 0.25) {
            ModdedPackets.sendToServer(new CordDetachC2SPacket(entity, false));
            return InteractionResult.SUCCESS;
        }
        if(entity.endpoint2.type() == WireEndpointType.SOCKET
                && hitPos.distanceToSqr(entity.endpoint2.getExactPosition(level)) < 0.25) {
            ModdedPackets.sendToServer(new CordDetachC2SPacket(entity, true));
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
}

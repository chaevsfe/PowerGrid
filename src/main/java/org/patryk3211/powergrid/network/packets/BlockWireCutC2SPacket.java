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
package org.patryk3211.powergrid.network.packets;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.patryk3211.powergrid.PowerGrid;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.patryk3211.powergrid.electricity.wire.BlockWireEntity;
import org.patryk3211.powergrid.network.C2SPacket;

import java.util.ArrayList;
import java.util.List;

public class BlockWireCutC2SPacket implements C2SPacket {
    public final int entityId;
    public final int index1;
    public final int point1;
    public final int index2;
    public final int point2;

    public BlockWireCutC2SPacket(FriendlyByteBuf buf) {
        entityId = buf.readInt();
        index1 = buf.readInt();
        point1 = buf.readInt();
        index2 = buf.readInt();
        point2 = buf.readInt();
    }

    public BlockWireCutC2SPacket(BlockWireEntity entity, int index1, int point1, int index2, int point2) {
        this.entityId = entity.getId();
        if(index2 < index1) {
            this.index1 = index2;
            this.point1 = point2;
            this.index2 = index1;
            this.point2 = point1;
        } else {
            this.index1 = index1;
            this.index2 = index2;
            if(index1 == index2 && point2 < point1) {
                this.point1 = point2;
                this.point2 = point1;
            } else {
                this.point1 = point1;
                this.point2 = point2;
            }
        }
    }

    private static BlockWireEntity spawnWire2(BlockWireEntity wire1, Vec3 start, int wireCount, List<BlockWireEntity.Point> segments) {
        if(start == null || segments.isEmpty()) {
            wire1.setEndpoint2(null);
            return null;
        }
        var entity = BlockWireEntity.create(wire1.level(), start, new ItemStack(wire1.getItem(), wireCount), segments);
        entity.setColor(wire1.getColor());
        ((ServerLevel) wire1.level()).addFreshEntityWithPassengers(entity);
        entity.setEndpoint2(wire1.getEndpoint2());
        wire1.setEndpoint2(null);
        return entity;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeInt(index1);
        buf.writeInt(point1);
        buf.writeInt(index2);
        buf.writeInt(point2);
    }

    @Override
    public void handle(ServerPlayer player) {
        var entity = player.level().getEntity(entityId);
        if(!(entity instanceof BlockWireEntity wire)) {
            PowerGrid.LOGGER.debug("Received block wire cut packet with invalid entity from {}", player.getName().getString());
            return;
        }
        if(player.getMainHandItem().getItem() != ModdedItems.WIRE_CUTTER.get()
                && player.getOffhandItem().getItem() != ModdedItems.WIRE_CUTTER.get()) {
            PowerGrid.LOGGER.debug("Received wire cut packet without a wire cutter from {}", player.getName().getString());
            return;
        }
        if(wire.getBoundingBox().distanceToSqr(player.position()) > C2SPacket.MAX_INTERACTION_DISTANCE_SQUARED) {
            PowerGrid.LOGGER.debug("Received wire cut packet for an entity out of reach from {}", player.getName().getString());
            return;
        }
        if(!C2SPacket.mayEdit(player, wire.blockPosition()) || !C2SPacket.mayEdit(player, BlockPos.containing(wire.endPosition()))) {
            PowerGrid.LOGGER.debug("Received wire cut packet from a player who may not edit there {}", player.getName().getString());
            return;
        }
        if(index1 < 0 || index1 >= wire.segments.size() || index2 < 0 || index2 >= wire.segments.size()) {
            PowerGrid.LOGGER.debug("Received wire segment index out of bounds from {}", player.getName().getString());
            return;
        }
        if(point1 < 0 || point1 > wire.segments.get(index1).gridLength
                || point2 < 0 || point2 > wire.segments.get(index2).gridLength) {
            PowerGrid.LOGGER.debug("Received wire segment length out of bounds from {}", player.getName().getString());
            return;
        }
        int wireCount = wire.getWireCount();
        int gridLength2 = 0;
        var secondSegments = new ArrayList<BlockWireEntity.Point>();
        Vec3 secondStart = null;
        for(int i = index2; i < wire.segments.size(); ++i) {
            var segment = wire.segments.get(i);
            if(i == index2) {
                secondStart = segment.start.relative(segment.direction, point2 / 16f);
                var len = segment.gridLength - point2;
                if(len > 0) {
                    secondSegments.add(new BlockWireEntity.Point(segment.direction, len));
                    gridLength2 += len;
                }
            } else {
                secondSegments.add(new BlockWireEntity.Point(segment.direction, segment.gridLength));
                gridLength2 += segment.gridLength;
            }
        }
        float itemsPerMeter = wire.getWireEntry().itemsPerMeter();
        int wire2Count = (int) Math.ceil(gridLength2 / 16f * itemsPerMeter);
        while(wire.segments.size() > index1 + 1) {
            // Remove all segments above index1
            wire.segments.remove(wire.segments.size() - 1);
        }
        var last = wire.segments.remove(wire.segments.size() - 1);
        wire.segments.add(new BlockWireEntity.Point(last.direction, Math.min(last.gridLength, point1)));
        int gridLength1 = 0;
        for(var segment : wire.segments) {
            gridLength1 += segment.gridLength;
        }
        int wire1Count = (int) Math.ceil(gridLength1 / 16f * itemsPerMeter);
        if(gridLength1 >= gridLength2) {
            // Wire1 is the largest
            if(gridLength1 < 3) {
                // Too short, discard, no wire2 since it's even shorter.
                wire.discard();
            } else {
                if(gridLength2 >= 3 && wireCount > 1)
                    wire1Count = Math.min(wire1Count, wireCount - 1);
                wire.setItem(wire.getItem(), Math.min(wireCount, wire1Count));
                wireCount -= wire1Count;
                if (wireCount <= 0 || gridLength2 < 3) {
                    // Wire2 is discarded - not enough items
                    wire.setEndpoint2(null);
                } else {
                    // Spawn wire2
                    var wire2 = spawnWire2(wire, secondStart, Math.min(wire2Count, wireCount), secondSegments);
                    wireCount -= wire2Count;
                }
            }
        } else {
            // Wire2 is the largest
            if(gridLength2 < 3) {
                // Too short, discard wire2 but also wire1 since it's even shorter
                wire.discard();
            } else {
                if(gridLength1 >= 3 && wireCount > 1)
                    wire2Count = Math.min(wire2Count, wireCount - 1);
                var wire2 = spawnWire2(wire, secondStart, Math.min(wireCount, wire2Count), secondSegments);
                wireCount -= wire2Count;
                if (wireCount <= 0 || gridLength1 < 3) {
                    // Wire1 is discarded - not enough items
                    wire.discard();
                } else {
                    // Keep wire1
                    wire.setItem(wire.getItem(), Math.min(wire1Count, wireCount));
                    wireCount -= wire1Count;
                }
            }
        }
        if(wireCount > 0) {
            // Drop excess wires
            var cutter = player;
            for(; wireCount > 0; wireCount -= 64) {
                cutter.getInventory().placeItemBackInInventory(new ItemStack(wire.getItem(), Math.min(wireCount, 64)), Prediction.SERVER_ONLY);
            }
        }

        if(!wire.isRemoved()) {
            wire.bakeBoundingBoxes();
            wire.sendExtraData();
        }
    }
}

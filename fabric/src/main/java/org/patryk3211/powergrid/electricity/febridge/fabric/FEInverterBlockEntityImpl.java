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
package org.patryk3211.powergrid.electricity.febridge.fabric;

import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.electricity.febridge.FEInverterBlock;
import org.patryk3211.powergrid.electricity.febridge.FEInverterBlockEntity;
import team.reborn.energy.api.EnergyStorage;

public class FEInverterBlockEntityImpl extends FEInverterBlockEntity {
    private final InverterEnergyStorage storage = new InverterEnergyStorage();

    public FEInverterBlockEntityImpl(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Nullable
    public EnergyStorage getEnergyStorage(@Nullable Direction side) {
        if(side == getBlockState().getValue(FEInverterBlock.FACING))
            return storage;
        return null;
    }

    @Override
    protected void useEnergy(int amount) {
        storage.energy -= amount;
        if(storage.energy < 0)
            storage.energy = 0;
        setChanged();
    }

    @Override
    protected int storedEnergy() {
        return (int) storage.energy;
    }

    @Override
    protected void write(CompoundTag tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        tag.putInt("Energy", (int) storage.energy);
    }

    @Override
    protected void read(CompoundTag tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        storage.energy = tag.getInt("Energy");
    }

    public class InverterEnergyStorage extends SnapshotParticipant<Long> implements EnergyStorage {
        public long energy;

        @Override
        protected Long createSnapshot() {
            return energy;
        }

        @Override
        protected void readSnapshot(Long snapshot) {
            energy = snapshot;
        }

        @Override
        protected void onFinalCommit() {
            setChanged();
        }

        @Override
        public boolean supportsInsertion() {
            return true;
        }

        @Override
        public long insert(long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notNegative(maxAmount);
            long received = Math.min(maxAmount, Math.max(0, getCapacity() - energy));
            if(received > 0) {
                updateSnapshots(transaction);
                energy += received;
            }
            return received;
        }

        @Override
        public boolean supportsExtraction() {
            return false;
        }

        @Override
        public long extract(long maxAmount, TransactionContext transaction) {
            return 0;
        }

        @Override
        public long getAmount() {
            return energy;
        }

        @Override
        public long getCapacity() {
            return energyBufferSize();
        }
    }
}

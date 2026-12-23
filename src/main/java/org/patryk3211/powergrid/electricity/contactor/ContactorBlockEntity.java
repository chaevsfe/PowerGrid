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
package org.patryk3211.powergrid.electricity.contactor;

import com.zurrtum.create.api.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.collections.ModdedBlockEntities;
import org.patryk3211.powergrid.collections.ModdedConfigs;
import org.patryk3211.powergrid.collections.ModdedSoundEvents;
import org.patryk3211.powergrid.electricity.base.ElectricBlockEntity;
import org.patryk3211.powergrid.electricity.base.ThermalBehaviour;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.SwitchedWire;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class ContactorBlockEntity extends ElectricBlockEntity {
    private static final int SETTLE_TICKS = 100;

    private ElectricWire coil;

    @Nullable
    private SwitchedWire switch1;
    private SwitchedWire switch2;

    private int splitCooldown;
    private int settleTicks;

    private boolean state;
    private final Set<BlockPos> external = new HashSet<>();

    public ContactorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public @Nullable ThermalBehaviour specifyThermalBehaviour() {
        return ThermalBehaviour.fromConfig(this);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour<?>> behaviours) {
        super.addBehaviours(behaviours);
        electricBehaviour.reducedSync();
    }

    private List<ContactorBlockEntity> loadedRow() {
        assert level != null;
        var axis = getBlockState().getValue(ContactorBlock.HORIZONTAL_AXIS) == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        var row = new ArrayList<ContactorBlockEntity>();
        for(int step = 1; step >= -1; step -= 2) {
            var pos = worldPosition.relative(axis, step);
            while(level.isLoaded(pos)) {
                var contactor = level.getBlockEntity(pos, ModdedBlockEntities.CONTACTOR.get());
                if(contactor.isEmpty())
                    break;
                row.add(contactor.get());
                pos = pos.relative(axis, step);
            }
        }
        return row;
    }

    private void setState(boolean newState) {
        var changed = state != newState;
        state = newState;
        if(newState || external.isEmpty()) {
            if(switch1 != null) {
                switch1.setState(newState);
                switch2.setState(newState);
            } else if(newState) {
                electricBehaviour.rebuildCircuit(false);
            }
        }
        if(changed) {
            if(!level.isClientSide()) {
                // Play sound
                if (newState) {
                    ModdedSoundEvents.CONTACTOR_ON.playOnServer(level, worldPosition);
                } else {
                    ModdedSoundEvents.CONTACTOR_OFF.playOnServer(level, worldPosition);
                }
            }

            for(var contactor : loadedRow()) {
                if(newState) {
                    contactor.addExternal(this);
                } else {
                    contactor.removeExternal(this);
                }
            }
        }
        setChanged();
        updateComparators();
    }

    private void addExternal(ContactorBlockEntity be) {
        external.add(be.getBlockPos());
        if(!state) {
            if(switch1 == null) {
                electricBehaviour.rebuildCircuit(true);
            } else {
                splitCooldown = 0;
            }
            switch1.setState(true);
            switch2.setState(true);
            updateComparators();
        }
    }

    private void removeExternal(ContactorBlockEntity be) {
        external.remove(be.getBlockPos());
        if(external.isEmpty() && !state && switch1 != null) {
            switch1.setState(false);
            switch2.setState(false);
            updateComparators();
        }
    }

    private void updateComparators() {
        level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
    }

    @Override
    public void initialize() {
        super.initialize();
        // Apply state read from NBT
        var state = this.state;
        this.state = false;
        setState(state);
        if(!level.isClientSide()) {
            for(var contactor : loadedRow()) {
                if(contactor.state)
                    addExternal(contactor);
            }
        }
    }

    @Override
    public void unpaused() {
        settleTicks = state ? SETTLE_TICKS : 0;
    }

    @Override
    public void electricalTick() {
        applyPower(switch1);
        applyPower(switch2);
        applyPower(coil);

        var I = Math.abs(coil.current());
        if(coil.isConverged()) {
            if (I > 2.0f) {
                setState(true);
                splitCooldown = 0;
                settleTicks = 0;
            } else if (I >= 2.0f * ModdedConfigs.server().electricity.holdingCurrentPercent.getF()) {
                settleTicks = 0;
            } else if (settleTicks > 0) {
                --settleTicks;
            } else {
                setState(false);
            }
        }
        if(!state && external.isEmpty() && switch1 != null && splitCooldown++ >= 100) {
            electricBehaviour.rebuildCircuit(false);
        }
    }

    public int getSignal() {
        return switch1 == null || !switch1.getState() ? 0 : 15;
    }

    @Override
    public void remove() {
        super.remove();
        // Removed contactor as external holder of state
        setState(false);
    }

    @Override
    protected void read(ValueInput tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        if(!clientPacket) {
            state = tag.getBooleanOr("State", false);
        } else {
            setState(tag.getBooleanOr("State", false));
        }
    }

    @Override
    protected void write(ValueOutput tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        tag.putBoolean("State", state);
    }

    @Override
    public void buildCircuit(CircuitBuilder builder) {
        builder.setTerminalCount(6);
        coil = builder.connect(resistance("coil"), builder.terminalNode(0), builder.terminalNode(1));

        if(state || (external != null && !external.isEmpty())) {
            splitCooldown = 0;
            switch1 = builder.connectSwitch(resistance("switch"), builder.terminalNode(2), builder.terminalNode(3), state);
            switch2 = builder.connectSwitch(resistance("switch"), builder.terminalNode(4), builder.terminalNode(5), state);
        } else {
            switch1 = null;
            switch2 = null;
        }
    }
}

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
package org.patryk3211.powergrid.electricity.transformer;

import net.fabricmc.api.EnvironmentInterface;
import com.zurrtum.create.client.api.goggles.IHaveGoggleInformation;
import com.zurrtum.create.content.schematics.requirement.ItemRequirement;
import com.zurrtum.create.api.behaviour.BlockEntityBehaviour;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.collections.ModdedAdvancements;
import org.patryk3211.powergrid.collections.ModdedConfigs;
import org.patryk3211.powergrid.collections.ModdedItems;
import org.patryk3211.powergrid.electricity.base.ElectricBlockEntity;
import org.patryk3211.powergrid.electricity.base.IHelperTerminal;
import org.patryk3211.powergrid.electricity.base.ITerminalPlacement;
import org.patryk3211.powergrid.electricity.base.ThermalBehaviour;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.node.TransformerCoupling;
import org.patryk3211.powergrid.electricity.sim.special.SplitTransformerControllerWire;
import org.patryk3211.powergrid.utility.Lang;
import org.patryk3211.powergrid.utility.Unit;
import org.patryk3211.powergrid.utility.sound.SoundScapes;

import java.util.ArrayList;
import java.util.List;

import static org.patryk3211.powergrid.electricity.sim.special.SplitTransformerControllerWire.AVG_SAMPLE_COUNT;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import com.mojang.serialization.Codec;

@EnvironmentInterface(value = EnvType.CLIENT, itf = IHaveGoggleInformation.class)
public abstract class TransformerBlockEntity extends ElectricBlockEntity implements IHaveGoggleInformation, IHelperTerminal {
    protected TransformerCoilParameters primaryCoil;
    protected TransformerCoilParameters secondaryCoil;

    protected ElectricWire primaryStray;
    protected ElectricWire mutualInductance;
    protected TransformerCoupling coupling;

    protected SplitTransformerControllerWire couplingI1;
    protected SplitTransformerControllerWire couplingI2;

    public float lastCurrent;

    public TransformerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public @Nullable ThermalBehaviour specifyThermalBehaviour() {
        return ThermalBehaviour.fromConfig(this);
    }

    public abstract double coreAl();
    public abstract double couplingFactor();

    @Override
    public void addBehaviours(List<BlockEntityBehaviour<?>> behaviours) {
        super.addBehaviours(behaviours);
        registerAwardables(behaviours, ModdedAdvancements.TRANSFORMER);
    }

    @Override
    public void tick() {
        float power = 0;
        lastCurrent = 0;
        if(primaryStray != null && primaryStray.isConverged()) {
            var I1 = primaryStray.current();
            var P1 = I1 * I1 * primaryStray.getResistance();
            power += P1;
            lastCurrent += Math.abs(I1);
            if(Math.abs(I1) > 0.001) {
                award(ModdedAdvancements.TRANSFORMER);
            }
        }
        if(mutualInductance != null && mutualInductance.isConverged()) {
            var I3 = mutualInductance.current();
            var P3 = I3 * I3 * mutualInductance.getResistance();
            power += P3;
            lastCurrent += Math.abs(I3);
            if(Math.abs(I3) > 0.001) {
                award(ModdedAdvancements.TRANSFORMER);
            }
        }
        if(thermalBehaviour != null && !level.isClientSide())
            thermalBehaviour.applyTickPower(power);
        super.tick();
    }

    @Override
    public void electricalTick() {
        if(couplingI1 != null && couplingI1.isConverged() && couplingI2.isConverged()) {
            setUnsaved();
        }
    }

    @Environment(EnvType.CLIENT)
    public void tickAudio() {
        SoundScapes.play(SoundScapes.AmbienceGroup.HUM, worldPosition, 1.0f, lastCurrent / 20);
    }

    @Override
    protected void read(ValueInput tag, boolean clientPacket) {
        boolean rebuild = false;
        var primary = tag.child("Primary");
        if(primary.isPresent()) {
            rebuild |= primaryCoil.readNbt(primary.get());
        } else if(primaryCoil != null) {
            rebuild |= primaryCoil.clear();
        }

        var secondary = tag.child("Secondary");
        if(secondary.isPresent()) {
            rebuild |= secondaryCoil.readNbt(secondary.get());
        } else if(primaryCoil != null) {
            rebuild |= secondaryCoil.clear();
        }

        if(rebuild && electricBehaviour != null && !(clientPacket && tag.getByteOr("Rebuild", (byte) 0) > 0)) {
            electricBehaviour.rebuildCircuit(false);
        }

        if(splittingTransformers() && couplingI1 != null && couplingI2 != null) {
            var avgData = tag.listOrEmpty("TrAvgDat", Codec.DOUBLE).stream().toList();
            if(avgData.size() == AVG_SAMPLE_COUNT * 2) {
                for(int i = 0; i < AVG_SAMPLE_COUNT; ++i) {
                    couplingI1.samples[i] = i * 2 < avgData.size() ? avgData.get(i * 2) : 0.0;
                    couplingI2.samples[i] = i * 2 + 1 < avgData.size() ? avgData.get(i * 2 + 1) : 0.0;
                }
                couplingI1.avgHead = tag.getIntOr("PAvgHead", 0);
                couplingI2.avgHead = tag.getIntOr("SAvgHead", 0);
            }
        }

        super.read(tag, clientPacket);
    }

    @Override
    protected void write(ValueOutput tag, boolean clientPacket) {
        super.write(tag, clientPacket);

        if(primaryCoil != null && primaryCoil.isDefined()) {
            primaryCoil.writeNbt(tag.child("Primary"));
        }

        if(secondaryCoil != null && secondaryCoil.isDefined()) {
            secondaryCoil.writeNbt(tag.child("Secondary"));
        }

        if(splittingTransformers() && couplingI1 != null && couplingI2 != null) {
            var avgData = tag.list("TrAvgDat", Codec.DOUBLE);
            for(int i = 0; i < AVG_SAMPLE_COUNT; ++i) {
                avgData.add(couplingI1.samples[i]);
                avgData.add(couplingI2.samples[i]);
            }
            tag.putInt("PAvgHead", couplingI1.avgHead);
            tag.putInt("SAvgHead", couplingI2.avgHead);
        }
    }

    @Override
    public void writeSafe(ValueOutput tag) {
        super.writeSafe(tag);

        if(primaryCoil != null && primaryCoil.isDefined()) {
            primaryCoil.writeNbt(tag.child("Primary"));
        }

        if(secondaryCoil != null && secondaryCoil.isDefined()) {
            secondaryCoil.writeNbt(tag.child("Secondary"));
        }
    }

    @Override
    public ItemRequirement getRequiredItems(BlockState state) {
        var count = 0;
        if(primaryCoil != null)
            count += primaryCoil.getTurns();
        if(secondaryCoil != null)
            count += secondaryCoil.getTurns();
        var stacks = new ArrayList<ItemStack>();
        while(count > 0) {
            stacks.add(ModdedItems.WIRE.asStack(Math.min(count, 64)));
            count -= 64;
        }
        return new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, stacks);
    }

    public boolean isTerminalUsed(int index) {
        if(primaryCoil.isDefined()) {
            if(primaryCoil.getTerminal1() == index || primaryCoil.getTerminal2() == index)
                return true;
        }
        if(secondaryCoil.isDefined()) {
            if(secondaryCoil.getTerminal1() == index || secondaryCoil.getTerminal2() == index)
                return true;
        }
        return false;
    }

    public void makePrimary(int terminal1, int terminal2, int turns, Item item) {
        primaryCoil.set(terminal1, terminal2, turns, item);
        electricBehaviour.rebuildCircuit(false);
        if(level != null && !level.isClientSide()) {
            updateCoilBlockState();
        }
        notifyUpdate();
    }

    public boolean hasPrimary() {
        return primaryCoil.isDefined();
    }

    public TransformerCoilParameters getPrimary() {
        return primaryCoil;
    }

    public void makeSecondary(int terminal1, int terminal2, int turns, Item item) {
        secondaryCoil.set(terminal1, terminal2, turns, item);
        electricBehaviour.rebuildCircuit(false);
        if(level != null && !level.isClientSide()) {
            updateCoilBlockState();
        }
        notifyUpdate();
    }

    public boolean hasSecondary() {
        return secondaryCoil.isDefined();
    }

    public TransformerCoilParameters getSecondary() {
        return secondaryCoil;
    }

    public void removeSecondary() {
        secondaryCoil.clear();
        electricBehaviour.rebuildCircuit(false);
        if(level != null && !level.isClientSide()) {
            updateCoilBlockState();
        }
        notifyUpdate();
    }

    public void removePrimary() {
        primaryCoil.clear();
        electricBehaviour.rebuildCircuit(false);
        if(level != null && !level.isClientSide()) {
            updateCoilBlockState();
        }
        notifyUpdate();
    }

    public void updateCoilBlockState() {

    }

    public static float mutualMultiplier() {
        return ModdedConfigs.server().electricity.transformerMutualInductanceMultiplier.getF();
    }

    public static boolean splittingTransformers() {
        return ModdedConfigs.server().electricity.solver.splittingTransformers.get();
    }

    @Override
    public void buildCircuit(CircuitBuilder builder) {
        if(primaryCoil == null) {
            primaryCoil = new TransformerCoilParameters();
            secondaryCoil = new TransformerCoilParameters();
        }
        primaryStray = null;
        mutualInductance = null;
        coupling = null;
        couplingI1 = null;
        couplingI2 = null;

        var coreAl = coreAl();
        var couplingFactor = couplingFactor();
        var primaryTurns = primaryCoil.getTurns();
        var secondaryTurns = secondaryCoil.getTurns();

        builder.setTerminalCount(4);

        double primaryInductance = primaryTurns * primaryTurns * coreAl;
        double secondaryInductance = secondaryTurns * secondaryTurns * coreAl;

        if(primaryCoil.isDefined() && secondaryCoil.isDefined()) {
            boolean flipped = primaryTurns > secondaryTurns;
            var primaryCoil = flipped ? this.secondaryCoil : this.primaryCoil;
            var secondaryCoil = flipped ? this.primaryCoil : this.secondaryCoil;
            if(flipped) {
                var b = primaryTurns;
                primaryTurns = secondaryTurns;
                secondaryTurns = b;

                var b2 = primaryInductance;
                primaryInductance = secondaryInductance;
                secondaryInductance = b2;
            }

            float ratio = (float) secondaryTurns / primaryTurns;
            double mutualInductance = couplingFactor * primaryInductance;

            float primaryStray = (float) (primaryInductance - mutualInductance);
            float secondaryStray = (float) (secondaryInductance - ratio * ratio * mutualInductance);

            var Tnode = builder.addInternalNode();

            var P1 = builder.terminalNode(primaryCoil.getTerminal1());
            var P2 = builder.terminalNode(primaryCoil.getTerminal2());

            this.primaryStray = builder.connect(primaryStray, P1, Tnode);
            this.mutualInductance = builder.connect((float) mutualInductance * mutualMultiplier(), Tnode, P2);
            if(primaryTurns == secondaryTurns && splittingTransformers()) {
                // TODO: Consider allowing more variation in the ratio that splits networks.
                double sourceConductance = 1 / secondaryStray;
                double sinkConductance = 1 / mutualInductance;
                this.couplingI1 = new SplitTransformerControllerWire(P1, P2, sinkConductance, sourceConductance);
                this.couplingI2 = new SplitTransformerControllerWire(builder.terminalNode(secondaryCoil.getTerminal1()),
                        builder.terminalNode(secondaryCoil.getTerminal2()), sinkConductance, sourceConductance);
                this.couplingI1.secondary = this.couplingI2;
                this.couplingI2.secondary = this.couplingI1;
                builder.add(couplingI1);
                builder.add(couplingI2);
            } else {
                this.coupling = builder.couple(ratio, secondaryStray, Tnode, P2, builder.terminalNode(secondaryCoil.getTerminal1()), builder.terminalNode(secondaryCoil.getTerminal2()));
            }
        } else if(primaryCoil.isDefined()) {
            this.primaryStray = builder.connect((float) primaryInductance * mutualMultiplier(), builder.terminalNode(primaryCoil.getTerminal1()), builder.terminalNode(primaryCoil.getTerminal2()));
            this.mutualInductance = null;
            this.coupling = null;
        } else if(secondaryCoil.isDefined()) {
            this.primaryStray = builder.connect((float) secondaryInductance * mutualMultiplier(), builder.terminalNode(secondaryCoil.getTerminal1()), builder.terminalNode(secondaryCoil.getTerminal2()));
            this.mutualInductance = null;
            this.coupling = null;
        }
    }

    protected int connectedTerminalIndex(int index) {
        if(primaryCoil != null) {
            if(primaryCoil.getTerminal1() == index) {
                return primaryCoil.getTerminal2();
            } else if(primaryCoil.getTerminal2() == index) {
                return primaryCoil.getTerminal1();
            }
        }
        if(secondaryCoil != null) {
            if(secondaryCoil.getTerminal1() == index) {
                return secondaryCoil.getTerminal2();
            } else if(secondaryCoil.getTerminal2() == index) {
                return secondaryCoil.getTerminal1();
            }
        }
        return -1;
    }

    @Override
    public ITerminalPlacement connectedTerminal(BlockState state, int index) {
        if(!(getBlockState().getBlock() instanceof TransformerBlock block))
            return null;
        int outIndex = connectedTerminalIndex(index);
        if(outIndex >= 0)
            return block.terminal(state, outIndex);
        return null;
    }

    @Environment(EnvType.CLIENT)
    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if(!isPlayerSneaking)
            return false;

        Lang.builder().translate("gui.transformer.info_header").forGoggles(tooltip);
        Lang.builder().translate("gui.transformer.ratio")
                .style(ChatFormatting.GRAY)
                .forGoggles(tooltip);

        var primaryTurns = primaryCoil.getTurns();
        var secondaryTurns = secondaryCoil.getTurns();

        int largestCommonDenominator = 1;
        if(primaryTurns > 0 && secondaryTurns > 0) {
            for (int i = 2; i <= Math.max(primaryTurns, secondaryTurns); ++i) {
                if (primaryTurns % i == 0 && secondaryTurns % i == 0)
                    largestCommonDenominator = i;
            }
        }
        var n1 = Lang.number(primaryTurns / largestCommonDenominator);
        var n2 = Lang.number(secondaryTurns / largestCommonDenominator);
        var ratio = n1.add(Component.nullToEmpty(":")).add(n2);
        ratio.style(ChatFormatting.AQUA).forGoggles(tooltip, 1);
        if(primaryStray != null && mutualInductance != null) {
            float primary = (float) primaryStray.getResistance();
            float secondary = coupling != null ? coupling.getResistance() : couplingI1.getResistance();// * 0.01f;
            if(primaryTurns > secondaryTurns) {
                var r = primary;
                primary = secondary;
                secondary = r;
            }
            Lang.builder().translate("gui.transformer.primary_stray")
                    .style(ChatFormatting.GRAY)
                    .forGoggles(tooltip);
            Unit.RESISTANCE.formatWithPrefixes(primary)
                    .style(ChatFormatting.AQUA)
                    .forGoggles(tooltip, 1);
            Lang.builder().translate("gui.transformer.secondary_stray")
                    .style(ChatFormatting.GRAY)
                    .forGoggles(tooltip);
            Unit.RESISTANCE.formatWithPrefixes(secondary)
                    .style(ChatFormatting.AQUA)
                    .forGoggles(tooltip, 1);
            Lang.builder().translate("gui.transformer.parallel_resistance")
                    .style(ChatFormatting.GRAY)
                    .forGoggles(tooltip);
            Unit.RESISTANCE.formatWithPrefixes(mutualInductance.getResistance())
                    .style(ChatFormatting.AQUA)
                    .forGoggles(tooltip, 1);
        } else if(primaryStray != null) {
            Lang.builder().translate("gui.transformer.parallel_resistance")
                    .style(ChatFormatting.GRAY)
                    .forGoggles(tooltip);
            Unit.RESISTANCE.formatWithPrefixes(primaryStray.getResistance())
                    .style(ChatFormatting.AQUA)
                    .forGoggles(tooltip, 1);
        }
        return true;
    }
}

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
package org.patryk3211.powergrid.kinetics.generator.winding;

import com.zurrtum.create.api.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.collections.ModdedBlockEntities;
import org.patryk3211.powergrid.collections.ModdedConfigs;
import org.patryk3211.powergrid.electricity.GlobalElectricNetworks;
import org.patryk3211.powergrid.electricity.base.*;
import org.patryk3211.powergrid.electricity.sim.calculation.Precalculated;
import org.patryk3211.powergrid.electricity.sim.calculation.Precalculated1;
import org.patryk3211.powergrid.electricity.sim.calculation.StampedSupplier;
import org.patryk3211.powergrid.electricity.sim.special.LRSeriesWire;
import org.patryk3211.powergrid.electricity.sim.special.TransmissionLinePart;
import org.patryk3211.powergrid.electricity.wire.BlockWireEndpoint;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.patryk3211.powergrid.kinetics.generator.winding.WindingBlock.AXIS;
import static org.patryk3211.powergrid.kinetics.generator.winding.WindingBlock.PART;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class WindingBlockEntity extends ElectricBlockEntity implements IMultipartSync {
    /**
     * This is the main block entity of multiple windings connected by housings.
     */
    private BlockPos ownerPosition;
    /**
     * These are all the main block entities which are connected in parallel.
     */
    private Set<BlockPos> parallelPositions;
    /**
     * This is the main block entity of a single winding.
     */
    private WindingBlockEntity mainBE;
    /**
     * These are all the block entities of a single winding.
     */
    private Set<WindingBlockEntity> collectedBEs;

    private float resistance = 0.1f;
    private int totalCoilCount = 0;
    private LRSeriesWire coilWire;
    private final Precalculated1<Float, StampedSupplier<LRSeriesWire>> fieldValue = new Precalculated1<>(WindingBlockEntity::fieldCalc, 0.001f);
    private float I = 0, Vprev = 0;

    private boolean rebuildParallels = false;

    public WindingBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        fieldValue.updateDependency(() -> coilWire);
        setLazyTickRate(40);
    }

    public static float coilConstant() {
        return ModdedConfigs.server().kinetics.generatorControls.windingCoilConstant.getF();
    }

    private boolean isMain() {
        return getBlockState().getValue(PART) == 0;
    }

    private static double fieldStrength(double current) {
        final float I_sat = ModdedConfigs.server().kinetics.generatorControls.fieldSaturationCurrent.getF();
        current = (I_sat * Math.tanh(1.5 * current / I_sat)) + current * 0.05;
        return current * coilConstant() + 0.001;
    }

    private static void fieldCalc(Supplier<LRSeriesWire> coilSupplier, Precalculated<Float>.ValueHandler handler) {
        var coil = coilSupplier.get();
        if(coil == null)
            return;
        if(!coil.isConverged())
            return;
        double Bprev = handler.get();
        double B = fieldStrength(coil.current());
        if(Bprev * B < 0) {
            handler.emit((float) (0.001 * Math.signum(B)));
        } else {
            handler.emit((float) B);
        }
    }

    public Precalculated<Float> fieldStrengthCalc() {
        var be = getSimElementHolder();
        if(be == null)
            return null;
        return be.fieldValue;
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour<?>> behaviours) {
        if(isMain()) {
            electricBehaviour = new ElectricBehaviour(this);
        } else {
            var block = (WindingBlock) getBlockState().getBlock();
            electricBehaviour = new ProxyElectricBehaviour(this, () -> block.getMainBlockPos(level, worldPosition));
        }
        behaviours.add(electricBehaviour);

        thermalBehaviour = specifyThermalBehaviour();
        if(thermalBehaviour != null)
            behaviours.add(thermalBehaviour);
    }

    @Override
    public @Nullable ThermalBehaviour specifyThermalBehaviour() {
        var thermal = ThermalBehaviour.fromConfig(this);
        if(thermal != null) {
            thermal.overheatCallback(() -> {
                assert level != null;
                var block = (WindingBlock) getBlockState().getBlock();
                block.walk(level, worldPosition, (pos1, state) -> {
                    level.destroyBlock(pos1, false);
                });
            });
        }
        return thermal;
    }

    private Optional<WindingBlockEntity> findParallel(BlockPos thisPos, Direction side) {
        assert level != null;
        var checkPos = thisPos.relative(side);
        var checkState = level.getBlockState(checkPos);
        var thisState = level.getBlockState(thisPos);

        var thisConnectible = (IWindingConnectable) thisState.getBlock();
        if(!(checkState.getBlock() instanceof IWindingConnectable checkConnectible))
            return Optional.empty();
        if(!thisConnectible.canConnect(thisState, side))
            return Optional.empty();
        if(!checkConnectible.canConnect(checkState, side.getOpposite()))
            return Optional.empty();
        if(!(checkState.getBlock() instanceof WindingBlock)) {
            // We need to go through a connectible block into another winding.
            var sideOut = checkConnectible.getOtherSide(checkState, side.getOpposite());
            if(!checkConnectible.canConnect(checkState, sideOut))
                return Optional.empty();
            checkPos = checkPos.relative(sideOut);
            checkState = level.getBlockState(checkPos);
            if(!(checkState.getBlock() instanceof WindingBlock windingBlock) || !windingBlock.canConnect(checkState, sideOut.getOpposite()))
                return Optional.empty();
        }
        if(checkState.getValue(AXIS) != thisState.getValue(AXIS))
            return Optional.empty();
        return ((WindingBlock) checkState.getBlock()).getMainBlockEntity(level, checkPos);
    }

    @NotNull
    private Collection<TransmissionLinePart> wires() {
        if(electricBehaviour == null)
            return List.of();
        return GlobalElectricNetworks.getWorldNetworks(level).findConnectedWires(electricBehaviour);
    }

    private void rewire() {
        if(electricBehaviour != null) {
            var wires = wires();
            if(electricBehaviour instanceof ProxyElectricBehaviour proxy)
                proxy.refreshEndpoints();
            wires.forEach(TransmissionLinePart::refreshEndpointNodes);
        }
    }

    public void addElectricBehaviour() {
        var wires = wires();
        if(electricBehaviour == null) {
            electricBehaviour = new ElectricBehaviour(this);
            attachBehaviourLate(electricBehaviour);
        } else if(electricBehaviour instanceof ProxyElectricBehaviour proxy) {
            electricBehaviour = new ElectricBehaviour(this);
            electricBehaviour.inheritConnections(proxy);
            attachBehaviourLate(electricBehaviour);
        }
        wires.forEach(TransmissionLinePart::refreshEndpointNodes);
    }

    public void removeElectricBehaviour() {
        var wires = wires();
        ElectricBehaviour old = null;
        if(electricBehaviour != null && !(electricBehaviour instanceof ProxyElectricBehaviour)) {
            old = electricBehaviour;
            electricBehaviour = new ProxyElectricBehaviour(this, () -> ownerPosition);
            electricBehaviour.inheritConnections(old);
            // Pause to remove internals
            old.pause();
            attachBehaviourLate(electricBehaviour);
            var networks = GlobalElectricNetworks.getWorldNetworks(level);
            var nodes = electricBehaviour.getExternalNodes();
            for(var node : old.getExternalNodes()) {
                if(node.endpoint instanceof BlockWireEndpoint endpoint && endpoint.getTerminal() < nodes.size())
                    networks.addAndMigrateNode(node, nodes.get(endpoint.getTerminal()));
            }
            // Drop nodes
            coilWire = null;
        }
        wires.forEach(TransmissionLinePart::refreshEndpointNodes);
        if(old != null)
            old.remove();
    }

    private void collectWindingParts() {
        assert level != null;
        var block = (WindingBlock) getBlockState().getBlock();
        if(isMain()) {
            mainBE = this;
            collectedBEs = new HashSet<>();
            block.walk(level, worldPosition, (pos1, state) -> {
                var opt = level.getBlockEntity(pos1, ModdedBlockEntities.WINDING.get());
                if(opt.isEmpty()) {
                    level.destroyBlock(pos1, false);
                    return;
                }
                var be = opt.get();
                collectedBEs.add(be);
                if(be.collectedBEs != null && be != this) {
                    // Moving ownership
                    // These parallels will hopefully be picked back up.
                    if(be.ownerPosition != null) {
                        // This is a parallel
                        level.getBlockEntity(be.ownerPosition, ModdedBlockEntities.WINDING.get())
                                .ifPresent(WindingBlockEntity::dissolveParallels);
                    } else if(be.parallelPositions != null) {
                        if(parallelPositions == null)
                            parallelPositions = new HashSet<>();
                        parallelPositions.addAll(be.parallelPositions);
                        // This is an owner
                        for(var parallelPos : parallelPositions) {
                            var be2 = level.getBlockEntity(parallelPos, ModdedBlockEntities.WINDING.get());
                            be2.ifPresent(winding -> {
                                winding.ownerPosition = worldPosition;
                            });
                        }
                        be.ownerPosition = null;
                        be.parallelPositions = null;
                        be.electricBehaviour.breakConnections();
                        be.removeElectricBehaviour();
                    }
                    // Move collected segments
                    be.collectedBEs.forEach(other -> {
                        other.mainBE = this;
                        collectedBEs.add(other);
                    });
                    be.collectedBEs = null;
                    be.mainBE = this;
                    if(be.electricBehaviour != null) {
                        be.electricBehaviour.remove();
                        be.electricBehaviour = null;
                        be.removeBehaviour(ElectricBehaviour.TYPE);
                        // Drop nodes
                        be.coilWire = null;
                    }
                }
                be.mainBE = this;
            });
        } else {
            var opt = block.getMainBlockEntity(level, worldPosition);
            if(opt.isEmpty()) {
                if(!level.isClientSide() && !block.reachesUnloaded(level, worldPosition))
                    level.destroyBlock(worldPosition, false);
                return;
            }
            mainBE = opt.get();
            if(mainBE.collectedBEs == null)
                return;
            boolean reloaded = mainBE.collectedBEs.removeIf(be -> be != this && be.getBlockPos().equals(worldPosition));
            if(mainBE.collectedBEs.add(this) && !reloaded) {
                // Late segment join
                mainBE.electricBehaviour.breakConnections();
                mainBE.calculateElectricalParameters();
                mainBE.safeRebuildParallels();
            }
        }
    }

    public void makeMain() {
        assert level != null;
        if(mainBE == null || mainBE == this)
            return;
        collectedBEs = mainBE.collectedBEs;
        collectedBEs.remove(mainBE);
        collectedBEs.forEach(be -> be.mainBE = this);
        calculateElectricalParameters();
        if(!level.isClientSide() || isVirtual())
            safeRebuildParallels();
    }

    @Override
    public void initialize() {
        assert level != null;
        if(collectedBEs == null) {
            collectWindingParts();
            if(isMain())
                rebuildParallels();
        }
        if(isMain() && ownerPosition == null)
            calculateElectricalParameters();
        if(parallelPositions != null) {
            // Everything is set up, and we haven't even initialized, make sure wires know where to go.
            parallelPositions.forEach(pos -> level.getBlockEntity(pos, ModdedBlockEntities.WINDING.get())
                    .ifPresent(WindingBlockEntity::rewire));
        }
        super.initialize();
    }

    public int getCoilCount() {
        if(collectedBEs == null)
            collectWindingParts();
        return collectedBEs.size();
    }

    private void clearScheduledChange() {
        rebuildParallels = false;
        if(collectedBEs == null)
            return;
        for(var be : collectedBEs) {
            be.rebuildParallels = false;
        }
    }

    private void calculateElectricalParameters() {
        assert level != null;
        // This makes sure that ownership (which could change if collection method is called) is correct.
        totalCoilCount = getCoilCount();
        if(ownerPosition != null && !ownerPosition.equals(worldPosition)) {
            // If non-owner calls this method then its structure (and possibly resistance) has changed
            level.getBlockEntity(ownerPosition, ModdedBlockEntities.WINDING.get())
                    .ifPresent(WindingBlockEntity::calculateElectricalParameters);
            return;
        }
        resistance = totalCoilCount * resistance();
        if(parallelPositions != null) {
            var iter = parallelPositions.iterator();
            while (iter.hasNext()) {
                var windingPos = iter.next();
                var be = level.getBlockEntity(windingPos, ModdedBlockEntities.WINDING.get());
                if (be.isPresent()) {
                    var winding = be.get();
                    totalCoilCount += winding.getCoilCount();
                    resistance += winding.getCoilCount() * winding.resistance();
                } else {
                    iter.remove();
                }
            }
        }
        if(coilWire == null) {
            // We only need the nodes on the owner block entity
            addElectricBehaviour();
        } else {
            coilWire.setLR(resistance * 0.01f, resistance);
        }
        if(!level.isClientSide())
            sendData();
    }

    @Override
    protected void read(ValueInput tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        if(clientPacket) {
            ownerPosition = null;
            parallelPositions = null;
            if(isMain()) {
                var owner = tag.read("Owner", BlockPos.CODEC);
                if (owner.isPresent()) {
                    ownerPosition = owner.get();
                    removeElectricBehaviour();
                } else if(mainBE != null) {
                    calculateElectricalParameters();
                }
                var parallel = tag.getIntArray("Parallel");
                if (parallel.isPresent()) {
                    var data = parallel.get();
                    parallelPositions = new HashSet<>();
                    for (int i = 0; i + 2 < data.length; i += 3) {
                        var pos = new BlockPos(data[i], data[i + 1], data[i + 2]);
                        parallelPositions.add(pos);
                    }
                    if(mainBE != null) {
                        // If main block entity is set then the initialization has happened
                        calculateElectricalParameters();
                    }
                }
            }
        }
        I = tag.getFloatOr("I", 0.0f);
        Vprev = tag.getFloatOr("Vprev", 0.0f);
        if(coilWire != null) {
            coilWire.setCurrent(I, Vprev);
        }/* else {
            this.I = I;
            this.Vprev = Vprev;
        }*/
        fieldValue.setValue((float) fieldStrength(I));
    }

    @Override
    protected void write(ValueOutput tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        if(coilWire != null) {
            tag.putFloat("I", (float) coilWire.current());
            tag.putFloat("Vprev", (float) coilWire.getVprev());
        }
        if(clientPacket) {
            if(isMain()) {
                if (ownerPosition != null) {
                    tag.putIntArray("Owner", new int[]{ownerPosition.getX(), ownerPosition.getY(), ownerPosition.getZ()});
                }
                if (parallelPositions != null) {
                    var data = parallelPositions.stream()
                            .flatMap(pos -> Stream.of(pos.getX(), pos.getY(), pos.getZ()))
                            .mapToInt(Integer::intValue)
                            .toArray();
                    tag.putIntArray("Parallel", data);
                }
            }
        }
    }

    @Override
    public void buildCircuit(CircuitBuilder builder) {
        if(ownerPosition == null) {
            builder.setTerminalCount(2);
            var R = Math.max(resistance, resistance());
            coilWire = new LRSeriesWire(R * 0.01f, R, builder.terminalNode(0), builder.terminalNode(1));
            coilWire.setCurrent(I, Vprev);
            I = 0;
            Vprev = 0;
            builder.add(coilWire);
        }
    }

    private Map<BlockPos, WindingBlockEntity> collectParallels() {
        assert level != null;
        var block = (WindingBlock) getBlockState().getBlock();
        var group = new LinkedHashMap<BlockPos, WindingBlockEntity>();
        var queue = new ArrayDeque<WindingBlockEntity>();
        group.put(worldPosition, this);
        queue.add(this);
        while(!queue.isEmpty()) {
            block.walk(level, queue.remove().worldPosition, (pos, state) -> {
                var axis = block.getParallelCheckAxis(state);
                for(var direction : Direction.AxisDirection.values()) {
                    findParallel(pos, Direction.get(direction, axis)).ifPresent(winding -> {
                        if(group.putIfAbsent(winding.worldPosition, winding) == null)
                            queue.add(winding);
                    });
                }
            });
        }
        return group;
    }

    private void rebuildParallels() {
        assert level != null;
        if(level.isClientSide() && !isVirtual())
            return;
        var group = collectParallels();
        for(var winding : group.values()) {
            if(winding.ownerPosition == null && winding.parallelPositions != null) {
                winding.takeParallels(group);
                return;
            }
        }
        takeParallels(group);
    }

    private void takeParallels(Map<BlockPos, WindingBlockEntity> group) {
        assert level != null;
        var formerParallels = new HashSet<BlockPos>();
        var formerOwners = new HashSet<BlockPos>();
        for(var winding : group.values()) {
            winding.clearScheduledChange();
            if(winding.parallelPositions != null)
                formerParallels.addAll(winding.parallelPositions);
            if(winding.ownerPosition != null)
                formerOwners.add(winding.ownerPosition);
            winding.parallelPositions = null;
        }
        ownerPosition = null;
        if(coilWire == null)
            addElectricBehaviour();
        for(var winding : group.values()) {
            if(winding == this)
                continue;
            if(parallelPositions == null)
                parallelPositions = new HashSet<>();
            parallelPositions.add(winding.worldPosition);
            if(worldPosition.equals(winding.ownerPosition) && winding.coilWire == null)
                continue;
            winding.ownerPosition = worldPosition;
            winding.removeElectricBehaviour();
            winding.sendData();
        }
        calculateElectricalParameters();
        boolean split = false;
        for(var pos : formerParallels) {
            if(group.containsKey(pos))
                continue;
            split = true;
            level.getBlockEntity(pos, ModdedBlockEntities.WINDING.get()).ifPresent(winding -> {
                if(winding.ownerPosition != null && group.containsKey(winding.ownerPosition))
                    winding.release();
            });
        }
        if(split)
            GlobalElectricNetworks.getWorldNetworks(level).remakeMovedWires(wires());
        for(var pos : formerOwners) {
            if(!group.containsKey(pos))
                level.getBlockEntity(pos, ModdedBlockEntities.WINDING.get()).ifPresent(winding -> winding.rebuildParallels = true);
        }
    }

    private void release() {
        ownerPosition = null;
        calculateElectricalParameters();
        rebuildParallels = true;
    }

    private void dissolveParallels() {
        assert level != null;
        if(parallelPositions != null) {
            for(var parallelPos : List.copyOf(parallelPositions)) {
                var be = level.getBlockEntity(parallelPos, ModdedBlockEntities.WINDING.get());
                be.ifPresent(WindingBlockEntity::release);
            }
            parallelPositions = null;
        }
        ownerPosition = null;
        calculateElectricalParameters();
    }

    private void moveParallelOwnership(WindingBlockEntity newOwner, boolean withoutThis) {
        assert level != null;
        if(newOwner == this)
            return;
        assert this.ownerPosition == null && (worldPosition.equals(newOwner.ownerPosition) || newOwner.ownerPosition == null);
        parallelPositions.remove(newOwner.worldPosition);
        if(!withoutThis)
            parallelPositions.add(worldPosition);
        newOwner.parallelPositions = parallelPositions;
        parallelPositions = null;
        if(!withoutThis)
            ownerPosition = newOwner.worldPosition;
        removeElectricBehaviour();
        newOwner.ownerPosition = null;
        newOwner.parallelPositions.forEach(bePos -> level.getBlockEntity(bePos, ModdedBlockEntities.WINDING.get())
                .ifPresent(be -> be.ownerPosition = newOwner.worldPosition));
        newOwner.calculateElectricalParameters();
    }

    public void onNeighborChanged(BlockPos neighborPos) {
        rebuildParallels = true;
    }

    private void safeRebuildParallels() {
        assert level != null;
        if(mainBE == null)
            return;
        if(mainBE.parallelPositions != null) {
            // This is the owner
            mainBE.rebuildParallels();
        } else if(mainBE.ownerPosition != null) {
            // Inform the owner
            var be = level.getBlockEntity(mainBE.ownerPosition, ModdedBlockEntities.WINDING.get());
            be.ifPresentOrElse(owner -> {
                owner.rebuildParallels();
                if(owner.worldPosition.equals(mainBE.ownerPosition) && (owner.parallelPositions == null || !owner.parallelPositions.contains(mainBE.worldPosition))) {
                    mainBE.rebuildParallels();
                    GlobalElectricNetworks.getWorldNetworks(level).remakeMovedWires(owner.wires());
                }
            }, mainBE::rebuildParallels);
        } else {
            // Simply rebuild
            mainBE.rebuildParallels();
        }
    }

    private WindingBlockEntity getSimElementHolder() {
        assert level != null;
        if(mainBE == null)
            return null;
        if(mainBE.ownerPosition != null) {
            if(mainBE.ownerPosition.equals(worldPosition)) {
                // A winding cannot be owned by itself.
                // This is an invalid state that can be caused if the client doesn't receive all data on time.
                return null;
            }
            var opt = level.getBlockEntity(mainBE.ownerPosition, ModdedBlockEntities.WINDING.get());
            if(opt.isPresent()) {
                var be = opt.get();
                return be.getSimElementHolder();
            }
        }
        if(mainBE.coilWire == null || mainBE.totalCoilCount == 0)
            return null;
        return mainBE;
    }

    public float windingCurrent() {
        var be = getSimElementHolder();
        if(be == null || !be.coilWire.isConverged())
            return 0;
        return (float) be.coilWire.current();
    }

    @Override
    public void remove() {
        assert level != null;
        // Always break connections when the winding is modified.
        if(mainBE != null) {
            for(var part : mainBE.wires()) {
                if(part.owner != null) {
                    part.owner.kill();
                } else {
                    part.remove();
                }
            }
            mainBE.electricBehaviour.breakConnections();
        }
        if(mainBE == this) {
            if(parallelPositions != null) {
                // This is the owner
                WindingBlockEntity newOwner = null;
                var iter = parallelPositions.iterator();
                while(newOwner == null && iter.hasNext()) {
                    var bePos = iter.next();
                    var be = level.getBlockEntity(bePos, ModdedBlockEntities.WINDING.get());
                    if(be.isPresent())
                        newOwner = be.get();
                }
                if(newOwner != null)
                    moveParallelOwnership(newOwner, true);
            } else if(ownerPosition != null) {
                // Inform the owner
                var be = level.getBlockEntity(ownerPosition, ModdedBlockEntities.WINDING.get());
                be.ifPresentOrElse(WindingBlockEntity::rebuildParallels, this::rebuildParallels);
            }
        } else if(mainBE != null) {
            // Segment of a winding
            mainBE.collectedBEs.remove(this);
            mainBE.calculateElectricalParameters();
            mainBE.safeRebuildParallels();
        }
        super.remove();
    }

    @Override
    public void tick() {
        if(rebuildParallels) {
            safeRebuildParallels();
            rebuildParallels = false;
        }
        super.tick();
        if(mainBE == null && !isRemoved() && !level.isClientSide())
            collectWindingParts();
    }

    @Override
    public void electricalTick() {
        float current = windingCurrent();
        if (thermalBehaviour != null)
            thermalBehaviour.applyTickPower(current * current * resistance());
        setUnsaved();
    }

    @Override
    public void forSync(Consumer<ISynchronizedElement> consumer) {
        consumer.accept(electricBehaviour);
        if(collectedBEs != null) {
            for (var collected : collectedBEs) {
                if (collected == this)
                    continue;
                consumer.accept(collected.thermalBehaviour);
            }
        }
        if(parallelPositions != null) {
            for(var parallel : parallelPositions) {
                level.getBlockEntity(parallel, ModdedBlockEntities.WINDING.get()).ifPresent(winding -> {
                    if(winding.collectedBEs != null) {
                        for (var collected : winding.collectedBEs) {
                            if (collected == this)
                                continue;
                            consumer.accept(collected.thermalBehaviour);
                        }
                    }
                });
            }
        }
    }

    public void debugDump(Player user) {
        if(!isMain()) {
            user.sendSystemMessage(Component.literal("Non-main, main dump:"));
            if(mainBE != null)
                mainBE.debugDump(user);
            return;
        } else {
            user.sendSystemMessage(Component.literal("Main").withStyle(ChatFormatting.BOLD));
        }
        if(ownerPosition != null) {
            user.sendSystemMessage(Component.literal("Owned winding").withStyle(ChatFormatting.GRAY));
            user.sendSystemMessage(Component.literal(" Owner: " + ownerPosition).withStyle(ChatFormatting.RED));
            var opt = level.getBlockEntity(ownerPosition, ModdedBlockEntities.WINDING.get());
            opt.ifPresentOrElse(be -> {
                user.sendSystemMessage(Component.literal("Owner dump:").withStyle(ChatFormatting.GRAY));
                be.debugDump(user);
            }, () -> {
                user.sendSystemMessage(Component.literal("Invalid or unloaded owner").withStyle(ChatFormatting.RED).withStyle(ChatFormatting.BOLD));
            });
        }
        if(parallelPositions != null) {
            user.sendSystemMessage(Component.literal("Owner winding").withStyle(ChatFormatting.GRAY).withStyle(ChatFormatting.BOLD));
            user.sendSystemMessage(Component.literal(" Owned windings (n = " + parallelPositions.size() + ")").withStyle(ChatFormatting.DARK_GRAY));
            for(var pos : parallelPositions) {
                user.sendSystemMessage(Component.literal(" - " + pos).withStyle(ChatFormatting.DARK_AQUA));
            }
        }
    }
}

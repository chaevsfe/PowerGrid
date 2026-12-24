package org.patryk3211.powergrid.general.ceilingtile.solar;

import org.patryk3211.powergrid.electricity.solarpanel.registry.SolarBiomeRegistry;
import org.patryk3211.powergrid.electricity.solarpanel.registry.SolarBiomeEntry;
import org.patryk3211.powergrid.compat.sable.SableCompanion;
import org.patryk3211.powergrid.compat.sable.math.JOMLConversion;
import com.zurrtum.create.api.contraption.transformable.TransformableBlockEntity;
import com.zurrtum.create.content.contraptions.StructureTransform;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.patryk3211.powergrid.collections.ModdedBlocks;
import org.patryk3211.powergrid.collections.ModdedTags;
import org.patryk3211.powergrid.electricity.GlobalElectricNetworks;
import org.patryk3211.powergrid.electricity.base.ElectricBehaviour;
import org.patryk3211.powergrid.electricity.base.ElectricBlockEntity;
import org.patryk3211.powergrid.electricity.base.ProxyElectricBehaviour;
import org.patryk3211.powergrid.electricity.base.ThermalBehaviour;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;
import org.patryk3211.powergrid.electricity.sim.node.CurrentSourceWire;
import org.patryk3211.powergrid.electricity.sim.special.PNJunctionWireSolar;
import org.patryk3211.powergrid.electricity.sim.special.TransmissionLinePart;
import org.patryk3211.powergrid.electricity.solarpanel.SolarHelper;

import java.util.*;

import static org.patryk3211.powergrid.electricity.solarpanel.SolarHelper.*;
import static org.patryk3211.powergrid.electricity.solarpanel.SolarPanelBlockEntity.isPast;
import static org.patryk3211.powergrid.electricity.solarpanel.SolarPanelBlockEntity.maxPanels;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;


public class CeilingTileSolarBlockEntity extends ElectricBlockEntity implements TransformableBlockEntity {
    protected CurrentSourceWire currentSource;
    protected ElectricWire seriesResistor;

    private boolean firstTick = true;
    private float ambientTemp = -2000f;
    private int rayCastDelay = 0;
    private float sunVisibility = 0;
    private boolean skyVisible = false;
    private float solarConstant = 1361;
    private SolarBiomeEntry solarBiomeEntry;
    private Vector3d panelNormal;
    protected Direction facing = Direction.DOWN; //imitate facing on normal horizontal panel
    private double irradiance;

    private final Map<BlockPos, CeilingTileSolarBlockEntity> connectedPanelBEs = new HashMap<>();
    private final Set<BlockPos> connectedPanels = new HashSet<>();
    private BlockPos controller;
    private BlockPos lastKnownPos;

    private boolean valid = true;

    public CeilingTileSolarBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void buildCircuit(CircuitBuilder builder) {
        builder.setTerminalCount(2);
        var node = builder.addInternalNode();
        currentSource = new CurrentSourceWire(node, builder.terminalNode(1), 0.00001f);
        seriesResistor = builder.connect((float) 1, node, builder.terminalNode(0));
        builder.add(currentSource);
        builder.add(seriesResistor);
    }

    private void makeProxy() {
        assert controller != null;
        if(electricBehaviour instanceof ProxyElectricBehaviour)
            return;
        List<TransmissionLinePart> wires = null;
        if(level != null)
            wires = GlobalElectricNetworks.getWorldNetworks(level).findConnectedWires(electricBehaviour);
        var old = electricBehaviour;
        electricBehaviour = new ProxyElectricBehaviour(this, () -> controller);
        electricBehaviour.inheritConnections(old);
        old.pause();
        attachBehaviourLate(electricBehaviour);
        currentSource = null;
        seriesResistor = null;
        if(wires != null)
            wires.forEach(TransmissionLinePart::refreshEndpointNodes);
    }

    private void makeMain() {
        assert controller == null;
        if(!(electricBehaviour instanceof ProxyElectricBehaviour proxy))
            return;
        List<TransmissionLinePart> wires = null;
        if(level != null)
            wires = GlobalElectricNetworks.getWorldNetworks(level).findConnectedWires(electricBehaviour);
        electricBehaviour = new ElectricBehaviour(this);
        electricBehaviour.inheritConnections(proxy);
        attachBehaviourLate(electricBehaviour);
        if(wires != null)
            wires.forEach(TransmissionLinePart::refreshEndpointNodes);
    }

    @Override
    public void electricalTick() {
        var world = getLevel();
        if (world == null || world.isClientSide()) return;
        if (currentSource == null) return;

        var worldPos = SableCompanion.INSTANCE.projectOutOfSubLevel(world,
                new Vector3d(this.getBlockPos().getX(), this.getBlockPos().getY(), this.getBlockPos().getZ()));
        var blockPos = BlockPos.containing(JOMLConversion.toMojang(worldPos));
        var subLevel = SableCompanion.INSTANCE.getContaining(this);

        if (firstTick || subLevel != null) {
            solarBiomeEntry = SolarBiomeRegistry.forBiome(world, blockPos);
            if (solarBiomeEntry != null && solarBiomeEntry.overrideTemp()) {
                ambientTemp = solarBiomeEntry.biomeTemp();
            } else {
                ambientTemp = ThermalBehaviour.getAmbientTemperature(world, blockPos);
            }
            if (solarBiomeEntry != null && solarBiomeEntry.overrideSolarConstant())
                solarConstant = solarBiomeEntry.solarConstant();
            if (ambientTemp <= ThermalBehaviour.ABSOLUTE_ZERO)
                ambientTemp = 22f;
            firstTick = false;
            getPlacedBlockRotation();
        }

        if(subLevel != null) {
            getPlacedBlockRotation();
            subLevel.logicalPose().orientation().transform(panelNormal);
            panelNormal.normalize();
        }

        var iter = connectedPanelBEs.values().iterator();
        while(iter.hasNext()) {
            var panel = iter.next();
            if(!panel.valid) {
                iter.remove();
                if(!panel.isChunkUnloaded()) {
                    connectedPanels.remove(panel.getBlockPos());
                    notifyUpdate();
                }
            }
        }

        int panelCount = 1 + connectedPanelBEs.size();
        float cloudCover = getWeather(world);
        irradiance = getIrradiance(getAM(world, blockPos), cloudCover, blockPos.getY(), world);

        double v0 = currentSource.potentialDifference();
        var currentCellTemp = SolarHelper.getCellTemp(irradiance, ambientTemp);
        double[] results = IVCurve(irradiance, currentCellTemp, v0, panelCount, 1);
        currentSource.setCurrent(results[0]);
        currentSource.setConductance(results[1]);
        seriesResistor.setResistance(RS * panelCount);
        super.electricalTick();
    }

    public double getIrradiance(double AM, double cloudCover, int YPos, Level world) {
        double transmittance = 1, irradiance;
        if (AM == Double.POSITIVE_INFINITY) {
            if (solarBiomeEntry == null || !solarBiomeEntry.disableAtmosphere())
                return 0;
            AM = 0;
        }

        if (solarBiomeEntry == null || !solarBiomeEntry.disableWeather())
            transmittance = 1 - cloudCover;
        if (solarBiomeEntry == null || !solarBiomeEntry.disableAtmosphere()) {
            irradiance = solarConstant * Math.pow(0.7, Math.pow(AM, 0.678));
            irradiance = irradiance * ((((YPos - 70) / 250f) * 0.04f) + 1); //70 is around average world height, but it could also be put to sea level
        } else {
            irradiance = solarConstant;
        }
        if (irradiance > solarConstant) irradiance = solarConstant;

        double sunAngle = getSunAngle(world, worldPosition);
        Vector3d sunDir = new Vector3d(-Math.sin(sunAngle), Math.cos(sunAngle), 0);
        if (sunDir.y <= 0 && (solarBiomeEntry == null || !solarBiomeEntry.enableFullRotation()))
            return 0;

        if (rayCastDelay-- == 0){
            if (connectedPanels.isEmpty()){
                sunVisibility = sunRaycast(world, null);
                rayCastDelay = world.getRandom().nextInt(41) + 10;
                skyVisible = skyCheck(world, this.getBlockPos());
            } else {
                if (controller == null){
                    var multiBlockCenter = getSolarPanelCenter(this.getBlockPos(), connectedPanels);
                    sunVisibility = sunRaycast(world, multiBlockCenter);
                    rayCastDelay = world.getRandom().nextInt(41) + 10;
                    skyVisible = skyCheck(world, BlockPos.containing(multiBlockCenter));
                } else {
                    rayCastDelay = world.getRandom().nextInt(41) + 10;
                }
            }
        }

        double cosIncidence = Math.max(0, sunDir.dot(panelNormal));
        cosIncidence = Math.max(0, cosIncidence);
        double diffuseLight = DIFFUSE_FRAC * (Math.max(0, sunDir.y) * irradiance * transmittance)
                * (1 + cloudCover) * ((1 + panelNormal.y()) / 2);
        double reflected = ALBEDO_FRAC * (Math.max(0, sunDir.y) * irradiance * transmittance) * ((1 - panelNormal.y()) / 2.0);

        if (!skyVisible || solarBiomeEntry != null && solarBiomeEntry.disableAtmosphere()) {
            diffuseLight = 0;
            reflected = 0;
        }
        return (irradiance * sunVisibility) * transmittance * cosIncidence + diffuseLight + reflected;
    }

    public float sunRaycast(Level world, Vec3 raycastPos) {
        BlockPos blockPos;
        if (raycastPos == null) {
            blockPos = this.getBlockPos();
        } else {
            blockPos = BlockPos.containing(raycastPos);
        }

        var d = SableCompanion.INSTANCE.projectOutOfSubLevel(world, new Vector3d(blockPos.getX() + .5,
                blockPos.getY() + .5, blockPos.getZ() + .5));
        blockPos = BlockPos.containing(d.x, d.y, d.z);

        int castLength = 0;
        ChunkAccess chunk;
        double sunAngle = getSunAngle(world, worldPosition);
        double sunX = -Math.sin(sunAngle);
        double sunY = Math.cos(sunAngle);
        boolean positiveX = sunX > 0;
        for (int i = 1; i <= 10; i++) {
            int xOffset = (positiveX ? i : -i) * 16;
            chunk = world.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(blockPos.getX() + xOffset),
                    SectionPos.blockToSectionCoord(blockPos.getZ()));
            if (chunk != null) {
                castLength = i * 16;
            } else {
                break;
            }
        }

        var centerBlockPos = Vec3.atCenterOf(blockPos).add(0, 0, 0);
        var end = centerBlockPos.add(new Vec3(sunX, sunY, 0).scale(castLength));
        var results = DDA(world, centerBlockPos, end);
        float returnValue = 1;
        for (DDAHit result : results) {
            BlockState blockState;
            if (result.contraption() != null) {
                blockState = result.contraption().getContraption().getBlocks().get(result.worldOrLocalPos()).state();
            } else {
                blockState = world.getBlockState(result.worldOrLocalPos());
            }

            if (blockState.is(ModdedBlocks.CEILING_TILE_SOLAR.get())) {
                if (result.worldOrLocalPos().equals(this.getBlockPos())) {
                    continue;
                } else if (world.getBlockEntity(result.worldOrLocalPos()) instanceof CeilingTileSolarBlockEntity be) {
                    if (CeilingTileSolarBlockEntity.areConnected(this, be)){
                        continue;
                    } else {
                        returnValue = 0;
                        break;
                    }
                } else {
                    returnValue = 0;
                    break;
                }
            }
            if (blockState.is(ModdedTags.Block.SOLAR_QUARTER_LIGHT.tag)) {
                returnValue *= .25f;
                continue;
            }
            if (blockState.is(ModdedTags.Block.SOLAR_HALF_LIGHT.tag)) {
                returnValue *= .5f;
                continue;
            }
            if (blockState.is(ModdedTags.Block.SOLAR_3QUARTER_LIGHT.tag)) {
                returnValue *= .75f;
                continue;
            }
            if (blockState.is(ModdedTags.Block.SOLAR_FULL_LIGHT.tag)){
                returnValue *= 1f;
                continue;
            }
            returnValue = 0;
            break;
        }
        return returnValue;
    }

    public void getPlacedBlockRotation() {
        var face = facing.getOpposite();
        var n = face.getUnitVec3i();
        panelNormal = new Vector3d(n.getX(), n.getY(), n.getZ());
    }

    @Override
    protected void write(ValueOutput tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        if(controller != null) {
            tag.store("Controller", BlockPos.CODEC, controller);
        } else {
            if(!connectedPanels.isEmpty()) {
                var list = tag.list("Connected", BlockPos.CODEC);
                for (var pos : connectedPanels) {
                    list.add(pos);
                }
            }
        }
        if(lastKnownPos != null)
            tag.store("LastKnownPos", BlockPos.CODEC, lastKnownPos);
    }

    @Override
    public void writeSafe(ValueOutput tag) {
        super.writeSafe(tag);
        if(lastKnownPos != null) {
            if (controller != null) {
                tag.store("Controller", BlockPos.CODEC, controller);
            } else {
                if (!connectedPanels.isEmpty()) {
                    var list = tag.list("Connected", BlockPos.CODEC);
                    for (var pos : connectedPanels) {
                        list.add(pos);
                    }
                }
            }
            tag.store("LastKnownPos", BlockPos.CODEC, lastKnownPos);
        }
    }

    @Override
    protected void read(ValueInput tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        Vec3i offset = null;
        var storedLastKnownPos = tag.read("LastKnownPos", BlockPos.CODEC);
        if(storedLastKnownPos.isPresent()) {
            lastKnownPos = storedLastKnownPos.get();
            if(!worldPosition.equals(lastKnownPos)) {
                offset = worldPosition.subtract(lastKnownPos);
            }
            lastKnownPos = worldPosition;
        } else {
            lastKnownPos = null;
        }
        connectedPanels.clear();
        var opt = tag.read("Controller", BlockPos.CODEC);
        if(opt.isPresent()) {
            controller = opt.get();
            if (offset != null)
                controller = controller.offset(offset);
            makeProxy();
        } else {
            controller = null;
            var list = tag.list("Connected", BlockPos.CODEC);
            if(list.isPresent()) {
                for(var pos : list.get()) {
                    if(offset != null)
                        pos = pos.offset(offset);
                    connectedPanels.add(pos);
                }
            }
            makeMain();
            if(level != null)
                discoverPanels();
        }
    }

    @Override
    public void initialize() {
        super.initialize();
        if(lastKnownPos == null)
            lastKnownPos = worldPosition;
        if(controller == null) {
            adoptPanels();
            discoverPanels();
        } else {
            if(!level.isLoaded(controller))
                return;
            var controllerBE = level.getBlockEntity(controller);
            if(controllerBE instanceof CeilingTileSolarBlockEntity solar) {
                solar.connectedPanelBEs.put(worldPosition, this);
                if(!level.isClientSide() && solar.controller == null && solar.connectedPanels.add(worldPosition))
                    solar.notifyUpdate();
            } else {
                // Controller is gone.
                controller = null;
                if(!level.isClientSide()) {
                    makeMain();
                    notifyUpdate();
                }
            }
        }
    }

    private void adoptPanels() {
        if(level.isClientSide())
            return;
        for(var pos : connectedPanels) {
            if(!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof CeilingTileSolarBlockEntity solarBE))
                continue;
            if(solarBE == this || solarBE.controller != null || !solarBE.connectedPanels.isEmpty())
                continue;
            solarBE.controller = worldPosition;
            solarBE.makeProxy();
            solarBE.notifyUpdate();
        }
    }

    private void discoverPanels() {
        assert level != null;
        connectedPanelBEs.clear();
        for(var pos : connectedPanels) {
            if(!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof CeilingTileSolarBlockEntity solarBE))
                continue;
            if(level.isClientSide() || worldPosition.equals(solarBE.controller))
                connectedPanelBEs.put(pos, solarBE);
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        valid = false;
    }

    @Override
    public void destroy() {
        super.destroy();
        var axis = facing.getAxis();
        getController().ifPresent(controller -> {
            // Put all panels into the pool
            var toCheck = new ArrayList<>(controller.connectedPanels);
            toCheck.add(controller.worldPosition);
            toCheck.remove(worldPosition);
            if(toCheck.isEmpty())
                return;
            var networks = GlobalElectricNetworks.getWorldNetworks(level);
            var wires = networks.findConnectedWires(controller.electricBehaviour);
            while(!toCheck.isEmpty()) {
                // Trace through blocks to find all connected panels.
                var island = new ArrayList<BlockPos>(25);
                var queue = new ArrayList<BlockPos>(25);
                var startingPos = toCheck.remove(0);
                queue.add(startingPos);
                island.add(startingPos);
                toCheck.remove(startingPos);
                while(!queue.isEmpty()) {
                    var pos = queue.remove(0);
                    for(var dir : Direction.values()) {
                        if(dir.getAxis() == axis)
                            continue;
                        var neighbor = pos.relative(dir);
                        if(toCheck.contains(neighbor)) {
                            toCheck.remove(neighbor);
                            island.add(neighbor);
                            queue.add(neighbor);
                        }
                    }
                }
                // Connect the discovered panels together.
                CeilingTileSolarBlockEntity newController = null;
                for(var pos : island) {
                    if(!(level.getBlockEntity(pos) instanceof CeilingTileSolarBlockEntity be))
                        continue;
                    newController = be;
                    newController.connectedPanels.clear();
                    newController.controller = null;
                    island.remove(pos);
                    break;
                }
                if(newController == null) {
                    // Empty island?
                    continue;
                }
                newController.connectedPanels.addAll(island);
                newController.makeMain();
                for(var pos : island) {
                    if(!(level.getBlockEntity(pos) instanceof CeilingTileSolarBlockEntity be))
                        continue;
                    be.controller = newController.getBlockPos();
                    be.makeProxy();
                    be.notifyUpdate();
                }
                newController.discoverPanels();
                newController.notifyUpdate();
            }
            networks.remakeWires(wires);
        });
    }

    public static boolean areConnected(CeilingTileSolarBlockEntity be1, CeilingTileSolarBlockEntity be2) {
        if(be1.controller == null && be2.controller == null) {
            // Two separate controllers, they cannot be connected.
            return false;
        }
        if(be1.controller != null && be2.controller != null) {
            // Same controller, so they are connected.
            return be1.controller.equals(be2.controller);
        }
        if(be1.controller != null && be1.controller.equals(be2.worldPosition)) {
            // be2 is controller of be1, connected.
            return true;
        }
        if(be2.controller != null && be2.controller.equals(be1.worldPosition)) {
            // be1 is controller of be2, connected.
            return true;
        }
        return false;
    }

    public Optional<CeilingTileSolarBlockEntity> getController() {
        if(controller == null)
            return Optional.of(this);
        if(!level.isLoaded(controller))
            return Optional.empty();
        if(level.getBlockEntity(controller) instanceof CeilingTileSolarBlockEntity be)
            return Optional.of(be);
        return Optional.empty();
    }

    public void connect(CeilingTileSolarBlockEntity panel) {
        assert controller == null;
        connectedPanels.add(panel.getBlockPos());
        connectedPanelBEs.put(panel.getBlockPos(), panel);
        panel.controller = worldPosition;
        panel.notifyUpdate();
        panel.makeProxy();
        notifyUpdate();
    }

    public static void splitMultiblock(CeilingTileSolarBlockEntity controller, int splittingCoordinate, Direction splittingPlane) {
        if(isPast(controller.worldPosition, splittingCoordinate, splittingPlane)) {
            splittingCoordinate += splittingPlane.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
            splittingPlane = splittingPlane.getOpposite();
        }
        var level = controller.level;
        assert level != null;
        var networks = GlobalElectricNetworks.getWorldNetworks(level);
        var wires = networks.findConnectedWires(controller.electricBehaviour);

        var iter = controller.connectedPanels.iterator();
        CeilingTileSolarBlockEntity secondController = null;
        while(iter.hasNext()) {
            var pos = iter.next();
            if(isPast(pos, splittingCoordinate, splittingPlane)) {
                var be = level.getBlockEntity(pos);
                if(!(be instanceof CeilingTileSolarBlockEntity solar))
                    continue;
                if(secondController == null) {
                    secondController = solar;
                    secondController.controller = null;
                    secondController.connectedPanels.clear();
                    secondController.connectedPanelBEs.clear();
                    secondController.makeMain();
                } else {
                    secondController.connect(solar);
                }
                iter.remove();
                controller.connectedPanelBEs.remove(pos);
            }
        }
        controller.notifyUpdate();
        networks.remakeWires(wires);
    }

    public static void mergeMultiblock(CeilingTileSolarBlockEntity controller1, CeilingTileSolarBlockEntity controller2) {
        assert controller1.level != null && controller1.level == controller2.level;
        if(controller1.connectedPanels.size() + controller2.connectedPanels.size() + 2 > maxPanels())
            return;
        var level = controller1.level;
        var wires1 = GlobalElectricNetworks.getWorldNetworks(level).findConnectedWires(controller1.electricBehaviour);
        var wires2 = GlobalElectricNetworks.getWorldNetworks(level).findConnectedWires(controller2.electricBehaviour);

        for(var pos : controller2.connectedPanels) {
            var be = level.getBlockEntity(pos);
            if(!(be instanceof CeilingTileSolarBlockEntity solar))
                continue;
            controller1.connect(solar);
        }
        controller2.connectedPanels.clear();
        controller2.connectedPanelBEs.clear();
        controller1.connect(controller2);

        wires1.forEach(TransmissionLinePart::refreshEndpointNodes);
        wires2.forEach(TransmissionLinePart::refreshEndpointNodes);
    }

    @Override
    public void transform(BlockEntity be, StructureTransform transform) {
        if(controller != null) {
            controller = transform
                    .applyWithoutOffset(controller.subtract(worldPosition))
                    .offset(worldPosition);
        } else {
            var positions = List.copyOf(connectedPanels);
            connectedPanels.clear();
            for(var pos : positions) {
                connectedPanels.add(transform
                        .applyWithoutOffset(pos.subtract(worldPosition))
                        .offset(worldPosition));
            }
        }
    }
}

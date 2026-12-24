package org.patryk3211.powergrid.electricity.transformer;

import com.simibubi.create.api.contraption.train.PortalTrackProvider;
import it.unimi.dsi.fastutil.objects.Object2ReferenceArrayMap;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.electricity.base.ElectricBlockEntity;
import org.patryk3211.powergrid.electricity.sim.special.SplitTransformerControllerWire;

import java.util.Map;
import java.util.UUID;

import static org.patryk3211.powergrid.electricity.sim.special.SplitTransformerControllerWire.AVG_SAMPLE_COUNT;
import static org.patryk3211.powergrid.electricity.transformer.NetherTransformerBlock.HORIZONTAL_AXIS;
import static org.patryk3211.powergrid.electricity.transformer.NetherTransformerBlock.PART;

public class NetherTransformerBlockEntity extends ElectricBlockEntity {
    private static final Map<UUID, TransformerEntry> TRANSFORMERS = new Object2ReferenceArrayMap<>();
    private static final int REMOVE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private UUID id;
    private GlobalPos linkedAt;
    private boolean secondary;

    private SplitTransformerControllerWire wire;

    public NetherTransformerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void initialize() {
        super.initialize();
        if(!(level instanceof ServerLevel))
            return;
        // Verify the portal exists.
        var state = getBlockState();
        int x = switch(state.getValue(PART)) {
            case 0, 2 -> 1;
            case 1, 3 -> -1;
            default -> throw new IllegalStateException();
        };
        var axis = state.getValue(HORIZONTAL_AXIS);
        var offsetPos = worldPosition.relative(axis, x);
        var portalState = level.getBlockState(offsetPos);
        if(!portalState.is(Blocks.NETHER_PORTAL)) {
            // Destroy this transformer without drops (other side was *likely* already destroyed)
            int y = switch(state.getValue(PART)) {
                case 0, 1 -> 1;
                case 2, 3 -> -1;
                default -> throw new IllegalStateException();
            };
            level.setBlock(worldPosition.above(y), Blocks.AIR.defaultBlockState(), REMOVE_FLAGS);
            level.setBlock(worldPosition, Blocks.AIR.defaultBlockState(), REMOVE_FLAGS);
        }
    }

    @Override
    public void paused() {
        super.paused();
        unregister();
    }

    @Override
    public void unpaused() {
        super.unpaused();
        if(id != null && level instanceof ServerLevel)
            register();
    }

    @Override
    public void buildCircuit(CircuitBuilder builder) {
        builder.setTerminalCount(2);
        wire = new SplitTransformerControllerWire(builder.terminalNode(0), builder.terminalNode(1), 0.0075, 75);
        builder.add(wire);
    }

    @Override
    public void electricalTick() {
        super.electricalTick();
    }

    @Override
    protected void write(CompoundTag tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        if(id == null || clientPacket)
            return;
        tag.putUUID("Link", id);
        if(linkedAt != null) {
            tag.putString("LinkedIn", linkedAt.dimension().location().toString());
            tag.put("LinkedAt", NbtUtils.writeBlockPos(linkedAt.pos()));
        }
        tag.putBoolean("Secondary", secondary);

        var avgData = new ListTag();
        for(int i = 0; i < AVG_SAMPLE_COUNT; ++i) {
            avgData.add(DoubleTag.valueOf(wire.samples[i]));
        }
        tag.put("TrAvgDat", avgData);
        tag.putInt("AvgHead", wire.avgHead);
    }

    @Override
    protected void read(CompoundTag tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        if(!tag.contains("Link") || clientPacket)
            return;
        boolean registered = unregister();
        id = tag.getUUID("Link");
        var linkedIn = ResourceLocation.tryParse(tag.getString("LinkedIn"));
        linkedAt = tag.contains("LinkedAt") && linkedIn != null
                ? GlobalPos.of(ResourceKey.create(Registries.DIMENSION, linkedIn), NbtUtils.readBlockPos(tag.getCompound("LinkedAt"))) : null;
        secondary = tag.getBoolean("Secondary");
        if(registered)
            register();
        var avgData = tag.getList("TrAvgDat", CompoundTag.TAG_DOUBLE);
        if(avgData.size() == AVG_SAMPLE_COUNT) {
            for(int i = 0; i < AVG_SAMPLE_COUNT; ++i) {
                wire.samples[i] = avgData.getDouble(i * 2);
            }
            wire.avgHead = tag.getInt("AvgHead");
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        unregister();
    }

    @Override
    public void destroy() {
        super.destroy();
        if(this.level instanceof ServerLevel level) {
            var state = getBlockState();
            var part = state.getValue(PART);
            var facing = Direction.fromAxisAndDirection(state.getValue(HORIZONTAL_AXIS), switch(part) {
                case 0, 2 -> Direction.AxisDirection.POSITIVE;
                case 1, 3 -> Direction.AxisDirection.NEGATIVE;
                default -> throw new IllegalStateException();
            });
            var otherSide = PortalTrackProvider.getOtherSide(level, new BlockFace(worldPosition, facing));
            if(otherSide == null)
                return;
            var otherLevel = otherSide.level();
            var otherPos = otherSide.face().getPos();
            int y = switch(part) {
                case 0, 1 -> 1;
                case 2, 3 -> -1;
                default -> throw new IllegalStateException();
            };
            var holder = this;
            if(id == null && level.getBlockEntity(worldPosition.above(y)) instanceof NetherTransformerBlockEntity half)
                holder = half;
            var link = holder.id;
            if(link == null || holder.isCopy() || holder.isOutranked())
                return;
            if(!isLinked(otherLevel, otherPos, y, link)) {
                // Try the opposite face
                otherPos = otherPos.relative(otherSide.face().getFace(), 2);
                if(!isLinked(otherLevel, otherPos, y, link))
                    return;
            }
            otherLevel.setBlock(otherPos, Blocks.AIR.defaultBlockState(), REMOVE_FLAGS);
            otherLevel.setBlock(otherPos.above(y), Blocks.AIR.defaultBlockState(), REMOVE_FLAGS);
        }
    }

    private static boolean isLinked(ServerLevel level, BlockPos pos, int y, UUID link) {
        return level.getBlockEntity(pos) instanceof NetherTransformerBlockEntity half1 &&
                level.getBlockEntity(pos.above(y)) instanceof NetherTransformerBlockEntity half2 &&
                (link.equals(half1.id) || link.equals(half2.id));
    }

    public void link(UUID id, boolean secondary) {
        unregister();
        this.id = id;
        this.linkedAt = here();
        this.secondary = secondary;
        if(!electricBehaviour.isPaused())
            register();
        setChanged();
    }

    private GlobalPos here() {
        return GlobalPos.of(level.dimension(), worldPosition);
    }

    private boolean isCopy() {
        return linkedAt != null && !linkedAt.equals(here());
    }

    private boolean isOutranked() {
        var entry = TRANSFORMERS.get(id);
        return entry != null && entry.getOwner(secondary) != null && entry.getOwner(secondary) != this;
    }

    private void forgetLink() {
        id = null;
        linkedAt = null;
        setChanged();
    }

    private void register() {
        var entry = TRANSFORMERS.computeIfAbsent(id, $ -> new TransformerEntry());
        var owner = entry.getOwner(secondary);
        if(owner != null && owner != this && !owner.isRemoved() && owner.level.getServer() == level.getServer()) {
            if(isCopy()) {
                forgetLink();
                return;
            }
            if(!owner.isCopy())
                return;
            owner.forgetLink();
        }
        entry.setOwner(secondary, this);
        entry.setWire(secondary, wire);
        if(linkedAt == null) {
            linkedAt = here();
            setChanged();
        }
    }

    private boolean unregister() {
        if(id == null)
            return false;
        var entry = TRANSFORMERS.get(id);
        if(entry == null || entry.getOwner(secondary) != this)
            return false;
        entry.setOwner(secondary, null);
        entry.setWire(secondary, null);
        if(entry.isEmpty())
            TRANSFORMERS.remove(id);
        return true;
    }

    private static class TransformerEntry {
        public SplitTransformerControllerWire wire1;
        public SplitTransformerControllerWire wire2;
        private NetherTransformerBlockEntity owner1;
        private NetherTransformerBlockEntity owner2;

        public void setWire1(@Nullable SplitTransformerControllerWire wire) {
            if(wire1 != null) {
                // Break link
                wire1.secondary = null;
                if(wire2 != null) {
                    // Break other side
                    wire2.secondary = null;
                }
            }
            wire1 = wire;
            if(wire1 == null)
                // Primary deleted
                return;
            // New wire is linked somewhere, delete the link
            if(wire1.secondary != null) {
                // Delete reference to this wire from the other side of the link
                wire1.secondary.secondary = null;
            }
            // Form link to secondary
            wire1.secondary = wire2;
            if(wire2 != null) {
                // Form link to primary
                wire2.secondary = wire1;
            }
        }

        public void setWire2(@Nullable SplitTransformerControllerWire wire) {
            if(wire2 != null) {
                // Break link
                wire2.secondary = null;
                if(wire1 != null) {
                    // Break other side
                    wire1.secondary = null;
                }
            }
            wire2 = wire;
            if(wire2 == null)
                // Primary deleted
                return;
            // New wire is linked somewhere, delete the link
            if(wire2.secondary != null) {
                // Delete reference to this wire from the other side of the link
                wire2.secondary.secondary = null;
            }
            // Form link to secondary
            wire2.secondary = wire1;
            if(wire1 != null) {
                // Form link to primary
                wire1.secondary = wire2;
            }
        }

        public void setWire(boolean secondary, @Nullable SplitTransformerControllerWire wire) {
            if(secondary) {
                setWire2(wire);
            } else {
                setWire1(wire);
            }
        }

        public NetherTransformerBlockEntity getOwner(boolean secondary) {
            return secondary ? owner2 : owner1;
        }

        public void setOwner(boolean secondary, @Nullable NetherTransformerBlockEntity owner) {
            if(secondary) {
                owner2 = owner;
            } else {
                owner1 = owner;
            }
        }

        public boolean isEmpty() {
            return wire1 == null && wire2 == null;
        }
    }
}

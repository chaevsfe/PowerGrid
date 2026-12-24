package org.patryk3211.powergrid.general.ceilingtile;

import com.zurrtum.create.content.equipment.wrench.IWrenchable;
import com.zurrtum.create.catnip.placement.IPlacementHelper;
import com.zurrtum.create.catnip.placement.PlacementHelpers;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.patryk3211.powergrid.collections.ModdedBlocks;

public interface CeilingBlock extends IWrenchable {
    default InteractionResult removeCeilingAttachment(UseOnContext context, ItemStack returnedAttachment) {
        var player = context.getPlayer();
        var level = context.getLevel();
        if(player != null && !player.isCreative() && !level.isClientSide())
            player.getInventory().placeItemBackInInventory(returnedAttachment, Prediction.SERVER_ONLY);

        if(!level.isClientSide()) {
            level.setBlockAndUpdate(context.getClickedPos(), ModdedBlocks.CEILING_TILE.getDefaultState());
            IWrenchable.playRemoveSound(level, context.getClickedPos());
        }
        return InteractionResult.SUCCESS;
    }

    default InteractionResult placementHelper(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if(hand != InteractionHand.MAIN_HAND)
            return InteractionResult.PASS;
        var stack = player.getMainHandItem();
        IPlacementHelper placementHelper = PlacementHelpers.get(CeilingTileBlock.placementHelperId);
        if(!player.isShiftKeyDown() && player.mayBuild()) {
            if(placementHelper.matchesItem(stack)) {
                placementHelper.getOffset(player, level, state, pos, hit)
                        .placeInWorld(level, (BlockItem) stack.getItem(), player, hand);
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }
}

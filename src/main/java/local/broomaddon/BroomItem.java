package local.broomaddon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BroomItem extends Item {
    final BroomVariant variant;

    public BroomItem(Properties properties) {
        this(properties, BroomVariant.MAGIC);
    }

    BroomItem(Properties properties, BroomVariant variant) {
        super(properties);
        this.variant = variant;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return useOn(context);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos block = context.getClickedPos();
        Player player = context.getPlayer();
        if (player == null || !level.mayInteract(player, block) || !player.mayUseItemAt(block.above(), Direction.UP, context.getItemInHand())) {
            return InteractionResult.FAIL;
        }

        VoxelShape surface = level.getBlockState(block).getCollisionShape(level, block);
        double height = block.getY() + (surface.isEmpty() ? 1.0 : surface.max(Direction.Axis.Y));
        BroomEntity broom = new BroomEntity(BroomAddon.BROOM_ENTITY.get(), level);
        broom.moveTo(block.getX() + 0.5, height, block.getZ() + 0.5, player.getYRot(), 0);
        if (height + broom.getBbHeight() > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(broom.getBoundingBox())
                || !level.noCollision(broom, broom.getBoundingBox().deflate(1.0E-6))) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            broom.setStoredItem(context.getItemInHand());
            if (!level.addFreshEntity(broom)) {
                return InteractionResult.FAIL;
            }
            context.getItemInHand().consume(1, player);
            level.gameEvent(player, GameEvent.ENTITY_PLACE, broom.position());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}

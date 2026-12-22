package local.broomaddon;

import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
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
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(speedLine("maximum", variant.maxSpeed));
        if (variant == BroomVariant.ICE) lines.add(speedLine("frozen", IcePath.MAX_SPEED));
        lines.add(speedLine("acceleration", variant.acceleration * SharedConstants.TICKS_PER_SECOND));
        lines.add(speedLine("turn", variant.turnPerTick));
        lines.add(speedLine("ascent", variant.ascent));
        lines.add(speedLine("descent", variant.descent));
    }

    private static Component speedLine(String key, double perTick) {
        long hundredths = Math.round(perTick * SharedConstants.TICKS_PER_SECOND * 100);
        Component value = Component.translatable("tooltip.broom_addon.number", hundredths / 100,
                String.format(Locale.ROOT, "%02d", hundredths % 100)).withStyle(ChatFormatting.AQUA);
        return Component.translatable("tooltip.broom_addon." + key, value).withStyle(ChatFormatting.GRAY);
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

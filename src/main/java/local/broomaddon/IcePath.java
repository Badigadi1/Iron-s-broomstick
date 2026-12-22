package local.broomaddon;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

final class IcePath extends Block {
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(BroomAddon.MOD_ID);
    static final DeferredBlock<IcePath> PATH = BLOCKS.register("ice_path", IcePath::new);
    static final double MAX_SPEED = BroomVariant.MAGIC.maxSpeed * 1.55;

    private IcePath() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.ICE).noLootTable().strength(-1, 3600000)
                .pushReaction(PushReaction.BLOCK));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LiquidBlock.LEVEL);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return false;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState()
                .setValue(LiquidBlock.LEVEL, state.getValue(LiquidBlock.LEVEL)));
    }

    static boolean overIce(BroomEntity broom) {
        Level level = broom.level();
        BlockPos pos = BlockPos.containing(broom.getX(), broom.getY(), broom.getZ());
        while (broom.getY() - pos.getY() <= 6) {
            BlockState state = level.getBlockState(pos);
            if (state.is(PATH.get()) || state.is(BlockTags.ICE) || state.is(BlockTags.SNOW)) {
                var shape = state.getShape(level, pos);
                return broom.getY() - pos.getY() <= 5 + (shape.isEmpty() ? 1 : shape.max(net.minecraft.core.Direction.Axis.Y));
            }
            if (!state.getCollisionShape(level, pos).isEmpty() || !state.getFluidState().isEmpty()) break;
            pos = pos.below();
        }
        return false;
    }

    // Keep the rider's feet above the future collision surface, also at the leading edge.
    static double limitDescent(Level level, double feet, Vec3 from, Vec3 motion) {
        double dy = motion.y;
        for (Vec3 point : new Vec3[]{from, from.add(motion)}) {
            BlockPos pos = BlockPos.containing(point.x, feet - .0001, point.z);
            if (level.getBlockState(pos).is(Blocks.WATER)) {
                dy = Math.max(dy, pos.getY() + 1 - feet);
            } else if (level.getBlockState(pos.below()).is(Blocks.WATER)) {
                dy = Math.max(dy, pos.getY() - feet);
            }
        }
        return dy;
    }

    static void freeze(BroomEntity broom, Vec3 movement) {
        Level level = broom.level();
        boolean alongZ = Math.abs(movement.z) >= Math.abs(movement.x);
        BlockPos center = BlockPos.containing(broom.getX(), broom.getY(), broom.getZ());
        for (int i = -1; i <= 1; i++) {
            BlockPos pos = center.offset(alongZ ? i : 0, 0, alongZ ? 0 : i);
            while (broom.getY() - pos.getY() <= 3) {
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.WATER) && broom.getY() >= pos.getY() + 1
                        && level.getWorldBorder().isWithinBounds(pos)) {
                    BlockState ice = PATH.get().defaultBlockState().setValue(LiquidBlock.LEVEL, state.getValue(LiquidBlock.LEVEL));
                    if (level.isUnobstructed(ice, pos, net.minecraft.world.phys.shapes.CollisionContext.empty())
                            && level.setBlockAndUpdate(pos, ice)) {
                        level.scheduleTick(pos, PATH.get(), 400);
                    }
                    break;
                }
                if (!state.isAir()) break;
                pos = pos.below();
            }
        }
    }
}

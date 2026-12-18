package local.broomaddon;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction.Axis;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class NatureBroomFlight {
    private NatureBroomFlight() {}

    static boolean touchesLeaves(Level level, AABB area) {
        return level.getBlockStatesIfLoaded(area).anyMatch(state -> state.is(BlockTags.LEAVES));
    }

    static Vec3 collide(BroomEntity broom, Vec3 motion, AABB box) {
        Level level = broom.level();
        AABB path = box.expandTowards(motion);
        List<VoxelShape> obstacles = new ArrayList<>(level.getEntityCollisions(broom, path));
        var border = level.getWorldBorder();
        if (border.isInsideCloseToBorder(broom, path)) {
            obstacles.add(border.getCollisionShape());
        }
        // Filter by the source block, even when a trunk and leaves have identical shapes.
        var blocks = new BlockCollisions<>(level, broom, path, false, (pos, shape) ->
                level.getBlockState(pos).is(BlockTags.LEAVES) ? Shapes.empty() : shape);
        blocks.forEachRemaining(shape -> {
            if (!shape.isEmpty()) {
                obstacles.add(shape);
            }
        });

        // Same order as Entity.collideWithShapes: vertical, then longest horizontal axis.
        double y = Shapes.collide(Axis.Y, box, obstacles, motion.y);
        box = box.move(0, y, 0);
        double x = motion.x;
        double z = motion.z;
        if (Math.abs(x) < Math.abs(z)) {
            z = Shapes.collide(Axis.Z, box, obstacles, z);
            x = Shapes.collide(Axis.X, box.move(0, 0, z), obstacles, x);
        } else {
            x = Shapes.collide(Axis.X, box, obstacles, x);
            z = Shapes.collide(Axis.Z, box.move(x, 0, 0), obstacles, z);
        }
        return new Vec3(x, y, z);
    }
}

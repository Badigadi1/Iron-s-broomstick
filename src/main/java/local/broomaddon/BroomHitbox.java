package local.broomaddon;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;

final class BroomHitbox extends PartEntity<BroomEntity> {
    private final double halfWidth;
    private final double bottom;
    private final double top;
    private final double center;
    private final double halfLength;

    BroomHitbox(BroomEntity broom, double width, double bottom, double top, double back, double front) {
        super(broom);
        halfWidth = width / 2;
        this.bottom = bottom;
        this.top = top;
        center = (back + front) / 2;
        halfLength = (front - back) / 2;
    }

    void updatePosition(float sine, float cosine) {
        BroomEntity broom = getParent();
        double x = broom.getX() - sine * center;
        double z = broom.getZ() + cosine * center;
        double dx = Math.abs(cosine) * halfWidth + Math.abs(sine) * halfLength;
        double dz = Math.abs(sine) * halfWidth + Math.abs(cosine) * halfLength;
        setPos(x, broom.getY() + bottom, z);
        setBoundingBox(new AABB(x - dx, getY(), z - dz, x + dx, broom.getY() + top, z + dz));
    }

    @Override
    public boolean isPickable() {
        return !getParent().isRemoved();
    }

    @Override
    public Entity getRootVehicle() {
        return getParent().getRootVehicle();
    }

    @Override
    public boolean is(Entity other) {
        return this == other || getParent() == other;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        return getParent().interact(player, hand);
    }

    @Override
    public InteractionResult interactAt(Player player, Vec3 hitPosition, InteractionHand hand) {
        return interact(player, hand);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return getParent().hurt(source, amount);
    }

    @Override
    public ItemStack getPickResult() {
        return getParent().getPickResult();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}

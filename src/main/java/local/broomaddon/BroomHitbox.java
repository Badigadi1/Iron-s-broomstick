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
    private final int index;

    BroomHitbox(BroomEntity broom, int index) {
        super(broom);
        this.index = index;
    }

    void updatePosition(float sine, float cosine) {
        BroomEntity broom = getParent();
        BroomVariant.Part part = broom.variant().parts.get(index);
        double halfWidth = part.width() * 0.5;
        double center = (part.back() + part.front()) * 0.5;
        double halfLength = (part.front() - part.back()) * 0.5;
        double x = broom.getX() - sine * center;
        double z = broom.getZ() + cosine * center;
        double dx = Math.abs(cosine) * halfWidth + Math.abs(sine) * halfLength;
        double dz = Math.abs(sine) * halfWidth + Math.abs(cosine) * halfLength;
        setPos(x, broom.getY() + part.bottom(), z);
        setBoundingBox(new AABB(x - dx, getY(), z - dz, x + dx, broom.getY() + part.top(), z + dz));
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

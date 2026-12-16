package local.broomaddon;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BroomEntity extends Entity {
    private static final EntityDataAccessor<ItemStack> ITEM = SynchedEntityData.defineId(BroomEntity.class, EntityDataSerializers.ITEM_STACK);
    static final float TURN_PER_TICK = 5.0F;
    private static final double MAX_SPEED = 0.5612;
    private static final double ACCELERATION = 0.019;
    private static final double COAST_DECELERATION = 0.012;
    private static final double BRAKE_DECELERATION = 0.054;
    private static final double ASCENT_SPEED = 0.17;
    private static final double DESCENT_SPEED = 0.095;
    private static final double SEAT_HEIGHT = 0.32;
    private static final int INPUT_TIMEOUT = 10;

    private BroomInput input;
    private long inputTime;
    private double speed;
    private Vec3 remotePosition = Vec3.ZERO;
    private float remoteYaw;
    private int interpolationSteps;
    private final BroomHitbox[] hitboxes = {
        new BroomHitbox(this, 0.60, 0.02, 0.52, -1.32, -0.91),
        new BroomHitbox(this, 0.82, 0.01, 0.54, -0.93, -0.46),
        new BroomHitbox(this, 0.66, 0.04, 0.48, -0.49, -0.26),
        new BroomHitbox(this, 0.38, 0.10, 0.44, -0.51, -0.29),
        new BroomHitbox(this, 0.20, 0.16, 0.35, -0.39, 0.02),
        new BroomHitbox(this, 0.20, 0.16, 0.35, 0.01, 0.37),
        new BroomHitbox(this, 0.20, 0.18, 0.47, 0.32, 0.68),
        new BroomHitbox(this, 0.20, 0.30, 0.48, 0.64, 1.15)
    };

    public BroomEntity(EntityType<? extends BroomEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        blocksBuilding = true;
        // NeoForge resolves the hitbox IDs on both sides as consecutive IDs after the parent.
        setId(ENTITY_COUNTER.getAndAdd(hitboxes.length + 1) + 1);
        positionHitboxes();
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        for (int i = 0; i < hitboxes.length; i++) {
            hitboxes[i].setId(id + i + 1);
        }
    }

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public BroomHitbox[] getParts() {
        return hitboxes;
    }

    @Override
    public void setPos(double x, double y, double z) {
        super.setPos(x, y, z);
        positionHitboxes();
    }

    @Override
    public void setYRot(float yaw) {
        super.setYRot(yaw);
        positionHitboxes();
    }

    private void positionHitboxes() {
        if (hitboxes != null) {
            float angle = getYRot() * Mth.DEG_TO_RAD;
            float sine = Mth.sin(angle);
            float cosine = Mth.cos(angle);
            for (BroomHitbox hitbox : hitboxes) {
                hitbox.updatePosition(sine, cosine);
            }
        }
    }

    void setStoredItem(ItemStack stack) {
        entityData.set(ITEM, stack.copyWithCount(1));
    }

    private ItemStack itemForm() {
        ItemStack storedItem = entityData.get(ITEM);
        return storedItem.isEmpty() ? new ItemStack(BroomAddon.BROOM.get()) : storedItem.copy();
    }

    void updateInput(BroomInput input) {
        this.input = input;
        inputTime = level().getGameTime();
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            interpolate();
        } else if (getFirstPassenger() instanceof Player rider) {
            fly(rider);
        }
    }

    private void fly(Player rider) {
        BroomInput controls = level().getGameTime() - inputTime <= INPUT_TIMEOUT ? input : null;
        int throttle = 0;
        double vertical = 0;
        if (controls != null) {
            if (!controls.pressed(BroomInput.FREE_LOOK)) {
                setYRot(Mth.approachDegrees(getYRot(), Mth.wrapDegrees(controls.yaw()), TURN_PER_TICK));
            }
            throttle = (controls.pressed(BroomInput.FORWARD) ? 1 : 0) - (controls.pressed(BroomInput.REVERSE) ? 1 : 0);
            boolean up = controls.pressed(BroomInput.ASCEND);
            boolean down = controls.pressed(BroomInput.DESCEND);
            vertical = up == down ? 0 : (up ? ASCENT_SPEED : -DESCENT_SPEED);
        }

        double target = throttle * MAX_SPEED;
        double step = throttle == 0 ? COAST_DECELERATION : (speed * throttle < 0 ? BRAKE_DECELERATION : ACCELERATION);
        speed += Mth.clamp(target - speed, -step, step);

        Vec3 seat = getPassengerRidingPosition(rider).subtract(rider.getVehicleAttachmentPoint(this));
        AABB riderBox = rider.getBoundingBox().move(seat.subtract(rider.position()));
        AABB envelope = getBoundingBox().minmax(riderBox);
        vertical = Mth.clamp(vertical, Math.min(0, level().getMinBuildHeight() - envelope.minY),
                Math.max(0, level().getMaxBuildHeight() - envelope.maxY));

        double angle = getYRot() * Mth.DEG_TO_RAD;
        Vec3 requested = new Vec3(-Math.sin(angle) * speed, vertical, Math.cos(angle) * speed);
        Vec3 allowed = collideBoundingBox(this, requested, envelope, level(), List.of());
        if (Math.abs(requested.x - allowed.x) > 1.0E-6 || Math.abs(requested.z - allowed.z) > 1.0E-6) {
            speed = 0;
        }
        move(MoverType.SELF, allowed);
        rider.fallDistance = 0;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        remotePosition = new Vec3(x, y, z);
        remoteYaw = yaw;
        if (remotePosition.distanceToSqr(position()) > 256) {
            setPos(remotePosition);
            setYRot(yaw);
            interpolationSteps = 0;
        } else {
            interpolationSteps = Math.max(1, steps);
        }
    }

    private void interpolate() {
        if (interpolationSteps > 0) {
            float blend = 1.0F / interpolationSteps;
            setPos(position().lerp(remotePosition, blend));
            setYRot(Mth.rotLerp(blend, getYRot(), remoteYaw));
            interpolationSteps--;
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (isRemoved() || isVehicle() || player.isPassenger() || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player.isSecondaryUseActive()) {
            if (player.getInventory().add(itemForm())) {
                discard();
            } else {
                player.displayClientMessage(Component.translatable("message.broom_addon.inventory_full"), true);
            }
            return InteractionResult.CONSUME;
        }
        EntityDimensions standing = player.getDimensions(Pose.STANDING);
        Vec3 attachment = standing.attachments().get(EntityAttachment.VEHICLE, 0, player.getYRot());
        AABB riderBox = standing.makeBoundingBox(getPassengerRidingPosition(player).subtract(attachment));
        double rise = 0;
        if (isObstructed(player, riderBox)) {
            // The rider attaches at the hips, so on the ground their feet can start below the broom.
            rise = Math.max(0, getY() - riderBox.minY) + 1.0E-4;
            AABB raisedRider = riderBox.move(0, rise, 0);
            if (isObstructed(player, raisedRider) || isObstructed(this, getBoundingBox().expandTowards(0, rise, 0))) {
                player.displayClientMessage(Component.translatable("message.broom_addon.no_mount_space"), true);
                return InteractionResult.CONSUME;
            }
        }
        if (player.startRiding(this)) {
            if (rise > 0) {
                setPos(getX(), getY() + rise, getZ());
            }
            positionRider(player);
        } else {
            player.displayClientMessage(Component.translatable("message.broom_addon.cannot_mount"), true);
        }
        return InteractionResult.CONSUME;
    }

    private boolean isObstructed(Entity entity, AABB box) {
        return box.maxY > level().getMaxBuildHeight()
                || level().getBlockCollisions(entity, box).iterator().hasNext();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || isInvulnerableTo(source) || !(source.getDirectEntity() instanceof Player)) {
            return false;
        }
        if (!level().isClientSide) {
            ejectPassengers();
            if (level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
                spawnAtLocation(itemForm());
            }
            discard();
            gameEvent(GameEvent.ENTITY_DAMAGE, source.getEntity());
        }
        return true;
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        input = null;
        speed = 0;
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return new Vec3(0, SEAT_HEIGHT * scale, 0);
    }

    @Override
    public boolean canBeCollidedWith() {
        return !isRemoved();
    }

    @Override
    public ItemStack getPickResult() {
        return itemForm();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ITEM, ItemStack.EMPTY);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setStoredItem(ItemStack.parseOptional(registryAccess(), tag.getCompound("BroomItem")));
        setNoGravity(true);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        ItemStack storedItem = entityData.get(ITEM);
        if (!storedItem.isEmpty()) {
            tag.put("BroomItem", storedItem.save(registryAccess()));
        }
    }
}

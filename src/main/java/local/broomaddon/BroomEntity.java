package local.broomaddon;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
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
    private static final double COAST_DECELERATION = 0.012;
    private static final double BRAKE_DECELERATION = 0.054;
    private static final double DISMOUNT_CLEARANCE = 0.0625;
    private static final double[] DISMOUNT_HEIGHT_OFFSETS = {0, 0.5, -0.5, 1};
    private static final int INPUT_TIMEOUT = 10;

    private BroomInput input;
    private long inputTime;
    private double speed;
    private Vec3 remotePosition = Vec3.ZERO;
    private float remoteYaw;
    private int positionSteps;
    private int rotationSteps;
    private BroomVariant variant = BroomVariant.MAGIC;
    private BloodBroomAttack bloodAttack;
    private int feedingTicks;
    private final BroomHitbox[] hitboxes;

    public BroomEntity(EntityType<? extends BroomEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        blocksBuilding = true;
        hitboxes = new BroomHitbox[BroomVariant.PART_COUNT];
        for (int i = 0; i < hitboxes.length; i++) {
            hitboxes[i] = new BroomHitbox(this, i);
        }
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

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (ITEM.equals(key)) {
            variant = entityData.get(ITEM).getItem() instanceof BroomItem item ? item.variant : BroomVariant.MAGIC;
            positionHitboxes();
        }
    }

    BroomVariant variant() {
        return variant;
    }

    boolean hasFireEffects() {
        return variant == BroomVariant.FIRE && isFlying();
    }

    boolean isFlying() {
        return isVehicle() && position().distanceToSqr(xo, yo, zo) > 1.0E-6;
    }

    @Override
    protected Component getTypeName() {
        return variant == BroomVariant.MAGIC ? super.getTypeName() : entityData.get(ITEM).getItem().getDescription();
    }

    @Override
    public boolean fireImmune() {
        return variant == BroomVariant.FIRE || super.fireImmune();
    }

    static boolean protects(Player player) {
        return player.getVehicle() instanceof BroomEntity broom && broom.variant == BroomVariant.FIRE;
    }

    static void clearRiderFire(Player rider) {
        rider.clearFire();
        rider.setSharedFlagOnFire(false);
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
            if (hasFireEffects()) {
                emitSparks();
            }
        } else if (getFirstPassenger() instanceof Player rider) {
            if (shouldDismount(rider)) {
                rider.stopRiding();
                return;
            }
            Vec3 start = position();
            fly(rider);
            if (shouldDismount(rider)) {
                rider.stopRiding();
            } else if (variant == BroomVariant.BLOOD) {
                if (bloodAttack == null) {
                    bloodAttack = new BloodBroomAttack();
                }
                bloodAttack.sweep(this, rider, position().subtract(start));
            } else if (variant == BroomVariant.NATURE && ++feedingTicks >= 15 * SharedConstants.TICKS_PER_SECOND) {
                feedingTicks = 0;
                if (rider.getFoodData().needsFood()) {
                    rider.getFoodData().eat(1, 0);
                }
            }
        }
    }

    private void emitSparks() {
        double yaw = getYRot() * Mth.DEG_TO_RAD;
        double backX = Math.sin(yaw);
        double backZ = -Math.cos(yaw);
        for (int i = 0; i < 3; i++) {
            double distance = 1.1 + random.nextDouble() * 0.54;
            double across = random.triangle(0, 0.26);
            level().addParticle(ParticleTypes.SMALL_FLAME,
                    getX() + backX * distance - backZ * across, getY() + 0.26 + random.triangle(0, 0.25),
                    getZ() + backZ * distance + backX * across,
                    backX * 0.08 + random.triangle(0, 0.06), random.triangle(0.015, 0.045),
                    backZ * 0.08 + random.triangle(0, 0.06));
        }
    }

    private boolean shouldDismount(Player rider) {
        // The passenger's cached fluid flags still describe the previous seat after fly().
        double eyeY = seatPosition(rider).y + rider.getEyeHeight();
        return isBroomSubmerged() || submergedAt(eyeY);
    }

    private boolean isBroomSubmerged() {
        return submergedAt(getY() + getBbHeight() * 0.5);
    }

    private boolean submergedAt(double y) {
        BlockPos pos = BlockPos.containing(getX(), y, getZ());
        var fluid = level().getFluidState(pos);
        return (fluid.is(FluidTags.WATER) || (variant != BroomVariant.FIRE && fluid.is(FluidTags.LAVA)))
                && y < pos.getY() + fluid.getHeight(level(), pos);
    }

    private Vec3 seatPosition(Player rider) {
        return getPassengerRidingPosition(rider).subtract(rider.getVehicleAttachmentPoint(this));
    }

    private void fly(Player rider) {
        BroomInput controls = level().getGameTime() - inputTime <= INPUT_TIMEOUT ? input : null;
        int throttle = 0;
        double vertical = 0;
        if (controls != null) {
            int turn = (controls.pressed(BroomInput.TURN_RIGHT) ? 1 : 0) - (controls.pressed(BroomInput.TURN_LEFT) ? 1 : 0);
            if (turn != 0) {
                setYRot(getYRot() + turn * variant.turnPerTick);
            }
            throttle = (controls.pressed(BroomInput.FORWARD) ? 1 : 0) - (controls.pressed(BroomInput.REVERSE) ? 1 : 0);
            boolean up = controls.pressed(BroomInput.ASCEND);
            boolean down = controls.pressed(BroomInput.DESCEND);
            vertical = up == down ? 0 : (up ? variant.ascent : -variant.descent);
        }

        double target = throttle * variant.maxSpeed;
        double step = throttle == 0 ? COAST_DECELERATION : (speed * throttle < 0 ? BRAKE_DECELERATION : variant.acceleration);
        speed += Mth.clamp(target - speed, -step, step);

        Vec3 seat = seatPosition(rider);
        AABB riderBox = rider.getBoundingBox().move(seat.subtract(rider.position()));
        AABB envelope = getBoundingBox().minmax(riderBox);
        vertical = Mth.clamp(vertical, Math.min(0, level().getMinBuildHeight() - envelope.minY),
                Math.max(0, level().getMaxBuildHeight() - envelope.maxY));

        double angle = getYRot() * Mth.DEG_TO_RAD;
        Vec3 requested = new Vec3(-Math.sin(angle) * speed, vertical, Math.cos(angle) * speed);
        boolean inLeaves = variant == BroomVariant.NATURE
                && NatureBroomFlight.touchesLeaves(level(), envelope.expandTowards(requested));
        Vec3 allowed = inLeaves ? NatureBroomFlight.collide(this, requested, envelope)
                : collideBoundingBox(this, requested, envelope, level(), List.of());
        if (Math.abs(requested.x - allowed.x) > 1.0E-6 || Math.abs(requested.z - allowed.z) > 1.0E-6) {
            speed = 0;
        }
        if (inLeaves) {
            // Entity.move would repeat the block sweep and stop at the very same leaves.
            setPos(position().add(allowed));
            tryCheckInsideBlocks();
        } else {
            move(MoverType.SELF, allowed);
        }
        rider.fallDistance = 0;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        Vec3 target = new Vec3(x, y, z);
        if (target.distanceToSqr(position()) > 256) {
            setPos(target);
            setYRot(yaw);
            setOldPosAndRot();
            positionSteps = 0;
            rotationSteps = 0;
            return;
        }
        int duration = Math.max(1, steps);
        // The network also sends position-only and rotation-only updates.
        if (!target.equals(new Vec3(lerpTargetX(), lerpTargetY(), lerpTargetZ()))) {
            remotePosition = target;
            positionSteps = duration;
        }
        if (Mth.wrapDegrees(yaw - lerpTargetYRot()) != 0) {
            remoteYaw = yaw;
            rotationSteps = duration;
        }
    }

    @Override
    public double lerpTargetX() {
        return positionSteps > 0 ? remotePosition.x : getX();
    }

    @Override
    public double lerpTargetY() {
        return positionSteps > 0 ? remotePosition.y : getY();
    }

    @Override
    public double lerpTargetZ() {
        return positionSteps > 0 ? remotePosition.z : getZ();
    }

    @Override
    public float lerpTargetYRot() {
        return rotationSteps > 0 ? remoteYaw : getYRot();
    }

    private void interpolate() {
        if (positionSteps > 0) {
            setPos(position().lerp(remotePosition, 1.0 / positionSteps));
            positionSteps--;
        }
        if (rotationSteps > 0) {
            setYRot(Mth.rotLerp(1.0F / rotationSteps, getYRot(), remoteYaw));
            rotationSteps--;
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
            // In creative, Inventory.add also reports success when it discards an overflow item.
            var inventory = player.getInventory();
            int slot = inventory.getFreeSlot();
            if (slot >= 0 && inventory.add(slot, itemForm())) {
                discard();
            } else {
                player.displayClientMessage(Component.translatable("message.broom_addon.inventory_full"), true);
            }
            return InteractionResult.CONSUME;
        }
        if (isBroomSubmerged()) {
            player.displayClientMessage(Component.translatable(variant == BroomVariant.FIRE
                    ? "message.broom_addon.underwater" : "message.broom_addon.submerged"), true);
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
        bloodAttack = null;
        feedingTicks = 0;
        input = null;
        speed = 0;
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        AABB broomBounds = boundsWithParts();

        Direction forward = Direction.fromYRot(getYRot());
        Direction right = forward.getClockWise();
        Direction[] directions = {right, right.getOpposite(), forward.getOpposite(), forward};
        double clearance = passenger.getBbWidth() / 2 + DISMOUNT_CLEARANCE;
        double baseY = Math.max(passenger.getY(), getY());
        for (double offset : DISMOUNT_HEIGHT_OFFSETS) {
            for (Direction side : directions) {
                double x = switch (side) {
                    case EAST -> broomBounds.maxX + clearance;
                    case WEST -> broomBounds.minX - clearance;
                    default -> getX();
                };
                double z = switch (side) {
                    case SOUTH -> broomBounds.maxZ + clearance;
                    case NORTH -> broomBounds.minZ - clearance;
                    default -> getZ();
                };
                Vec3 candidate = new Vec3(x, baseY + offset, z);
                if (canDismountAt(passenger, candidate, broomBounds)) {
                    return candidate;
                }
            }
        }

        Vec3 above = new Vec3(getX(), broomBounds.maxY + DISMOUNT_CLEARANCE, getZ());
        return canDismountAt(passenger, above, broomBounds) ? above : passenger.position();
    }

    AABB boundsWithParts() {
        AABB broomBounds = getBoundingBox();
        for (BroomHitbox part : hitboxes) {
            broomBounds = broomBounds.minmax(part.getBoundingBox());
        }
        return broomBounds;
    }

    private boolean canDismountAt(LivingEntity passenger, Vec3 position, AABB broomBounds) {
        for (Pose pose : passenger.getDismountPoses()) {
            AABB box = passenger.getLocalBoundsForPose(pose).move(position);
            if (!box.intersects(broomBounds) && box.minY >= level().getMinBuildHeight() && box.maxY <= level().getMaxBuildHeight()
                    && level().getWorldBorder().isWithinBounds(box) && level().noCollision(passenger, box)) {
                passenger.setPose(pose);
                return true;
            }
        }
        return false;
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction move) {
        super.positionRider(passenger, move);
        if (passenger instanceof Player rider) {
            if (variant == BroomVariant.FIRE && rider.isOnFire()) {
                clearRiderFire(rider);
            }
            if (level().isClientSide) {
                // Use the same start-of-tick point for the camera, rider and broom model.
                rider.xo = rider.xOld = xo + (rider.getX() - getX());
                rider.yo = rider.yOld = yo + (rider.getY() - getY());
                rider.zo = rider.zOld = zo + (rider.getZ() - getZ());
            }
            updateRiderOrientation(rider);
        }
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        if (level().isClientSide && passenger instanceof Player rider && rider.isLocalPlayer()) {
            float yaw = rider.getYRot();
            rider.yRotO = yaw + Mth.wrapDegrees(rider.yRotO - yaw);
        }
    }

    private void updateRiderOrientation(Player rider) {
        rider.yBodyRotO = yRotO;
        rider.setYBodyRot(getYRot());
        if (!level().isClientSide || rider.isLocalPlayer()) {
            rider.yHeadRotO = rider.getYRot() + Mth.wrapDegrees(rider.yRotO - rider.getYRot());
            rider.setYHeadRot(rider.getYRot());
        }
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return new Vec3(0, variant.seatHeight() * scale, 0);
    }

    @Override
    public boolean canBeCollidedWith() {
        return !isRemoved() && !isBroomSubmerged();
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

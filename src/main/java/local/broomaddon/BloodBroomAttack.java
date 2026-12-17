package local.broomaddon;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;

final class BloodBroomAttack {
    private static final DeferredHolder<Item, Item> BLOOD_VIAL = DeferredHolder.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "blood_vial"));
    private final Set<Integer> contacts = new HashSet<>();

    void sweep(BroomEntity broom, Player rider, Vec3 movement) {
        boolean moving = movement.lengthSqr() > 1.0E-6;
        if (!moving && contacts.isEmpty()) {
            return;
        }
        AABB bounds = broom.boundsWithParts();
        // Keep contact across the gap between the shaft and the blade, including a stop midway.
        AABB start = bounds.move(movement.reverse());
        contacts.removeIf(id -> {
            var entity = broom.level().getEntity(id);
            return entity == null || !start.intersects(entity.getBoundingBox());
        });
        if (!moving) {
            return;
        }
        var targets = broom.level().getEntitiesOfClass(LivingEntity.class, bounds.minmax(start),
                target -> target != rider && target.isAlive() && !target.isSpectator()
                        && (target instanceof Mob || target instanceof Player));
        double fraction = Math.min(1, movement.horizontalDistance() / broom.variant().maxSpeed);
        float damage = (float) (10 + 2 * fraction);
        for (LivingEntity target : targets) {
            if (rider.getVehicle() != broom) {
                break;
            }
            if (contacts.contains(target.getId()) || (target instanceof Player player && !rider.canHarmPlayer(player))
                    || !touches(broom, target.getBoundingBox(), movement)) {
                continue;
            }
            var trace = new ClipContext(broom.position().add(0, broom.variant().seatHeight(), 0),
                    target.getBoundingBox().getCenter(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, broom);
            if (broom.level().clip(trace).getType() != HitResult.Type.MISS) {
                continue;
            }
            contacts.add(target.getId());
            float before = target.getHealth() + target.getAbsorptionAmount();
            if (target.hurt(broom.damageSources().playerAttack(rider), damage)
                    && target.getHealth() + target.getAbsorptionAmount() < before) {
                fillBottle(rider.getInventory());
            }
        }
    }

    private static boolean touches(BroomEntity broom, AABB target, Vec3 movement) {
        if (crosses(broom.getBoundingBox(), target, movement)) {
            return true;
        }
        for (BroomHitbox part : broom.getParts()) {
            if (crosses(part.getBoundingBox(), target, movement)) {
                return true;
            }
        }
        return false;
    }

    // Cast the moving box's centre against the target expanded by the box's half extents.
    private static boolean crosses(AABB box, AABB target, Vec3 movement) {
        if (box.intersects(target)) {
            return true;
        }
        Vec3 end = box.getCenter();
        AABB expanded = target.inflate(box.getXsize() / 2, box.getYsize() / 2, box.getZsize() / 2);
        return expanded.clip(end, end.subtract(movement)).isPresent();
    }

    private static void fillBottle(Inventory inventory) {
        int stack = -1;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack bottles = inventory.getItem(i);
            if (bottles.is(Items.GLASS_BOTTLE)) {
                if (bottles.getCount() == 1) {
                    inventory.setItem(i, new ItemStack(BLOOD_VIAL.get()));
                    return;
                }
                stack = i;
            }
        }
        if (stack >= 0) {
            ItemStack vial = new ItemStack(BLOOD_VIAL.get());
            int slot = inventory.getSlotWithRemainingSpace(vial);
            if (slot < 0) {
                slot = inventory.getFreeSlot();
            }
            if (slot >= 0 && inventory.add(slot, vial)) {
                inventory.getItem(stack).shrink(1);
            }
        }
    }
}

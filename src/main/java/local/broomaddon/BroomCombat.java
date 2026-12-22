package local.broomaddon;

import io.redspace.ironsspellbooks.damage.ISSDamageTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

final class BroomCombat {
    private static final float SPELL_DAMAGE_TAKEN = .20F;
    private static final TagKey<DamageType> FIRE = school("fire_magic");
    private static final TagKey<DamageType> ICE = school("ice_magic");
    private static final TagKey<DamageType> LIGHTNING = school("lightning_magic");
    private static final String COOLDOWNS = "broom_addon:discharges";
    private static final DeferredHolder<Item, Item> BOTTLE = DeferredHolder.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "lightning_bottle"));

    private static TagKey<DamageType> school(String type) {
        return TagKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath("irons_spellbooks", type));
    }

    static void bottleLightning(Player player) {
        BloodBroomAttack.fillBottle(player.getInventory(), BOTTLE.get());
    }

    static boolean canHit(Player rider, LivingEntity target) {
        return target != rider && target.isAlive() && !target.isSpectator()
                && (target instanceof Player other ? rider.canHarmPlayer(other)
                    : !target.isAlliedTo(rider) && !rider.isAlliedTo(target));
    }

    private static boolean resistsSpell(BroomVariant variant, DamageSource source) {
        return switch (variant) {
            // Magma Bomb's lingering field has its own damage type outside the fire_magic tag.
            case FIRE -> source.is(FIRE) || source.is(ISSDamageTypes.FIRE_FIELD);
            case ICE -> source.is(ICE);
            default -> false;
        };
    }

    static void protect(EntityInvulnerabilityCheckEvent event) {
        if (!(event.getEntity() instanceof Player p && p.getVehicle() instanceof BroomEntity broom)) return;
        var source = event.getSource();
        // A spell tagged as environmental damage must still reach the partial reduction below.
        if (switch (broom.variant()) {
            case FIRE -> source.is(DamageTypeTags.IS_FIRE) && !resistsSpell(broom.variant(), source);
            case ICE -> source.is(DamageTypeTags.IS_FREEZING) && !resistsSpell(broom.variant(), source);
            case LIGHTNING -> source.is(DamageTypeTags.IS_LIGHTNING) || source.is(LIGHTNING);
            default -> false;
        }) event.setInvulnerable(true);
    }

    static void incoming(LivingIncomingDamageEvent event) {
        if (event.getEntity().level().isClientSide) return;
        var attacker = event.getSource().getEntity();
        if (WispEscort.isFaction(event.getEntity())) WispEscort.provoke(attacker);
        if (!(event.getEntity() instanceof Player p && p.getVehicle() instanceof BroomEntity broom)) return;
        if (resistsSpell(broom.variant(), event.getSource())) {
            event.setAmount(event.getAmount() * SPELL_DAMAGE_TAKEN);
        } else if (broom.variant() == BroomVariant.HOLY) {
            boolean undead = attacker != null && attacker.getType().is(EntityTypeTags.UNDEAD);
            event.setAmount(event.getAmount() * (undead ? .75F : .90F));
        }
    }

    static void retaliate(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Player rider && rider.level() instanceof ServerLevel level
                && rider.getVehicle() instanceof BroomEntity broom && broom.variant() == BroomVariant.LIGHTNING)) return;
        if (event.getNewDamage() <= 0 && event.getReduction(DamageContainer.Reduction.ABSORPTION) <= 0) return;
        var source = event.getSource();
        if (source.getDirectEntity() instanceof BroomEntity || !(source.getEntity() instanceof LivingEntity attacker)
                || !canHit(rider, attacker) || attacker.distanceToSqr(rider) > 32 * 32) return;

        long now = level.getGameTime();
        CompoundTag data = rider.getPersistentData();
        CompoundTag cooldowns = data.getCompound(COOLDOWNS);
        String id = attacker.getStringUUID();
        if (cooldowns.getLong(id) > now) return;
        cooldowns.getAllKeys().removeIf(key -> cooldowns.getLong(key) <= now);
        cooldowns.putLong(id, now + 40);
        data.put(COOLDOWNS, cooldowns);
        // Keep the rider as the credited attacker and the broom as a non-recursive direct source.
        attacker.hurt(level.damageSources().indirectMagic(broom, rider), 4);
        Vec3 start = broom.position().add(0, .45, 0);
        Vec3 end = attacker.getBoundingBox().getCenter();
        int steps = (int) (start.distanceTo(end) * 3) + 1;
        for (int i = 0; i <= steps; i++) {
            Vec3 p = start.lerp(end, (double) i / steps);
            level.sendParticles(BroomAddon.DISCHARGE.get(), p.x, p.y, p.z, 1, .075, .075, .075, 0);
        }
    }
}

package local.broomaddon;

import io.redspace.ironsspellbooks.entity.mobs.IMagicSummon;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

final class WispEscort {
    private static final String HOSTILE_UNTIL = "broom_addon:hostile_until";
    private final List<Shot> shots = new ArrayList<>();
    private final List<Push> pushes = new ArrayList<>();
    private int side = 1;
    private int cooldown;
    private UUID lastTarget;

    static boolean isFaction(Entity entity) {
        EntityType<?> type = entity.getType();
        return type == EntityType.PILLAGER || type == EntityType.VINDICATOR || type == EntityType.EVOKER
                || type == EntityType.ILLUSIONER || type == EntityType.RAVAGER || type == EntityType.VEX;
    }

    static void provoke(Entity attacker) {
        if (attacker instanceof IMagicSummon summon) attacker = summon.getSummoner();
        else if (attacker instanceof Vex vex) attacker = vex.getOwner();
        else if (attacker instanceof OwnableEntity pet) attacker = pet.getOwner();
        if (attacker instanceof Player p) {
            p.getPersistentData().putLong(HOSTILE_UNTIL, p.level().getGameTime() + 1200);
        }
    }

    private static boolean neutral(LivingEntity target) {
        return target instanceof Player p && p.getVehicle() instanceof BroomEntity broom
                && broom.variant() == BroomVariant.EVOCATION
                && p.level().getGameTime() >= p.getPersistentData().getLong(HOSTILE_UNTIL);
    }

    static void changeTarget(LivingChangeTargetEvent event) {
        if (isFaction(event.getEntity()) && neutral(event.getNewAboutToBeSetTarget())) {
            event.setNewAboutToBeSetTarget(null);
        }
    }

    static void clearTarget(EntityTickEvent.Pre event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof Mob mob
                && isFaction(mob) && neutral(mob.getTarget())) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
    }

    private static boolean hostile(Mob mob, Player rider) {
        if (!BroomCombat.canHit(rider, mob) || isFaction(mob) && neutral(rider)) return false;
        if (mob.getTarget() == rider || mob.getLastHurtMob() == rider) return true;
        return mob instanceof Enemy && !(mob instanceof NeutralMob)
                && mob.getType() != EntityType.SPIDER && mob.getType() != EntityType.CAVE_SPIDER;
    }

    private static boolean visible(Player rider, Vec3 start, Vec3 end) {
        return rider.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, rider)).getType() == HitResult.Type.MISS;
    }

    static Vec3 offset(int side) {
        // Clear the raised pages even from the low rear chase camera during turns.
        return new Vec3(1.05 * side, 1.56, .13);
    }

    void tick(BroomEntity broom, Player rider) {
        pushes.removeIf(Push::step);
        shots.removeIf(shot -> shot.step(broom, rider));
        if (cooldown > 0) cooldown--;
        if (cooldown > 0) return;
        Vec3 origin = broom.position().add(offset(side).yRot(-broom.getYRot() * net.minecraft.util.Mth.DEG_TO_RAD));
        var candidates = broom.level().getEntitiesOfClass(Mob.class, broom.getBoundingBox().inflate(13),
                m -> broom.distanceToSqr(m) <= 144 && hostile(m, rider) && rider.hasLineOfSight(m)
                        && visible(rider, origin, m.getBoundingBox().getCenter()));
        Mob target = candidates.stream().min(Comparator.comparing((Mob m) -> m.getUUID().equals(lastTarget))
                .thenComparingDouble(m -> broom.distanceToSqr(m))).orElse(null);
        if (target != null) {
            shots.add(new Shot(origin, target));
            lastTarget = target.getUUID();
            cooldown = 20;
            side = -side;
        }
    }

    private final class Shot {
        private Vec3 pos;
        private final Mob target;
        private int life = 20;

        Shot(Vec3 pos, Mob target) {
            this.pos = pos;
            this.target = target;
        }

        boolean step(BroomEntity broom, Player player) {
            if (--life < 0 || target.level() != broom.level() || !hostile(target, player)) return true;
            Vec3 delta = target.getBoundingBox().getCenter().subtract(pos);
            boolean hit = delta.lengthSqr() <= 1;
            Vec3 next = pos.add(hit ? delta : delta.normalize());
            if (!visible(player, pos, next)) return true;
            ServerLevel level = (ServerLevel) broom.level();
            for (int i = 0; i < 4; i++) {
                Vec3 p = pos.lerp(next, i * .25);
                level.sendParticles(BroomAddon.WISP_SHOT.get(), p.x, p.y, p.z, 1, .02, .02, .02, 0);
            }
            pos = next;
            if (hit && target.hurt(level.damageSources().indirectMagic(broom, player), 1)) {
                Vec3 away = target.position().subtract(broom.position()).multiply(1, 0, 1).normalize();
                double distance = 3 * (1 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
                target.setDeltaMovement(0, target.getDeltaMovement().y, 0);
                if (distance > 0) pushes.add(new Push(target, away.scale(distance / 6)));
            }
            return hit;
        }
    }

    // Move through collision resolution in six steps. Impulses would vary with ground friction.
    private static final class Push {
        private final Mob target;
        private final Vec3 displacement;
        private int remaining = 6;

        Push(Mob target, Vec3 displacement) {
            this.target = target;
            this.displacement = displacement;
        }

        boolean step() {
            if (!target.isAlive()) return true;
            target.move(MoverType.SELF, displacement);
            return --remaining == 0;
        }
    }
}

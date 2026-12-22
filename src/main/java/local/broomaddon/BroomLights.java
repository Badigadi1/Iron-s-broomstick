package local.broomaddon;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.phys.Vec3;

/** Temporary emitters for the client block light engine. Never place blocks or touch server light. */
public final class BroomLights {
    private static volatile LayerLightEventListener active;
    private static Long2IntOpenHashMap current = new Long2IntOpenHashMap();
    private static Long2IntOpenHashMap pending = new Long2IntOpenHashMap();
    private record Spark(Particle particle, int brightness, long expiry) {}
    private static final List<Spark> sparks = new ArrayList<>();

    static ParticleProvider<SimpleParticleType> particle(SimpleParticleType visual, int brightness) {
        return (type, level, x, y, z, dx, dy, dz) -> {
            // Delegate sprite choice and motion to vanilla. createParticle already enqueues it.
            Particle p = Minecraft.getInstance().particleEngine.createParticle(visual, x, y, z, dx, dy, dz);
            if (p != null) sparks.add(new Spark(p, brightness, level.getGameTime() + p.getLifetime() + 1));
            return null;
        };
    }

    public static int emission(Object engine, long pos) {
        // The integrated server runs in this JVM too. Only the matching client engine reads the map.
        return engine == active ? current.get(pos) : 0;
    }

    static void tick(Minecraft client) {
        ClientLevel level = client.level;
        var engine = level == null ? null : level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        if (engine != active) {
            current.clear();
            sparks.clear();
            active = engine;
        }
        if (level == null || client.isPaused()) return;
        pending.clear();
        var camera = client.getCameraEntity();
        sparks.removeIf(s -> !s.particle.isAlive() || level.getGameTime() >= s.expiry);
        if (camera != null) {
            for (var spark : sparks) {
                Vec3 p = spark.particle.getPos();
                if (p.distanceToSqr(camera.position()) < 64*64) emit(level, BlockPos.containing(p), spark.brightness);
            }
            for (var entity : level.entitiesForRendering()) {
                if (entity instanceof BroomEntity broom && broom.isAlive() && broom.distanceToSqr(camera) < 64*64
                        && broom.variant() != BroomVariant.MAGIC) {
                    new BroomLights(level, broom).collect(broom);
                }
            }
        }
        // Publish all changes before propagation so removing a brighter light preserves weaker neighbours.
        var old = current;
        current = pending;
        pending = old;
        for (long pos : old.keySet()) {
            if (!current.containsKey(pos)) engine.checkBlock(BlockPos.of(pos));
        }
        for (var entry : current.long2IntEntrySet()) {
            long pos = entry.getLongKey();
            int light = entry.getIntValue();
            BlockPos block = BlockPos.of(pos);
            // A server chunk update can replace a stationary lantern's client light data.
            if (old.get(pos) != light || engine.getLightValue(block) < light) engine.checkBlock(block);
        }
    }

    private final ClientLevel level;
    private final Vec3 origin;
    private final double sin, cos;

    private BroomLights(ClientLevel level, BroomEntity broom) {
        this.level = level;
        origin = broom.position();
        double yaw = broom.getYRot() * Mth.DEG_TO_RAD;
        sin = Math.sin(yaw);
        cos = Math.cos(yaw);
    }

    void add(double x, double y, double z, float brightness) {
        int value = Math.round(brightness);
        if (value <= 0) return;
        emit(level, BlockPos.containing(origin.x + x*cos - z*sin, origin.y + y, origin.z + z*cos + x*sin), value);
    }

    private static void emit(ClientLevel level, BlockPos block, int value) {
        long pos = block.asLong();
        if (pending.get(pos) >= value || level.isOutsideBuildHeight(block) || !level.hasChunkAt(block)) return;
        if (!level.getBlockState(block).isSolidRender(level, block)) pending.put(pos, value);
    }

    private void collect(BroomEntity broom) {
        float strength = broom.flightEffectStrength(1);
        switch (broom.variant()) {
            case FIRE -> {
                BroomAnimation.lights(broom, this, strength);
                add(0, .59, 1.01, 11*strength);
                add(0, .65, 1.1, 11*strength);
                add(0, .27, -1.18, 14*strength);
                add(0, .32, -1.86, 11*strength);
            }
            case BLOOD -> {
                add(0, .59, .98, 10*strength);
                for (int i = 0; i <= 4; i++) add(0, .5 + .08*i, .72 - .62*i, 9*strength);
            }
            case NATURE -> NatureBroomEffects.lights(broom, this, strength);
            default -> BroomAnimation.lights(broom, this, strength);
        }
    }
}

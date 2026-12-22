package local.broomaddon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

final class BroomAnimation {
    static final RenderType SPIRITS = BroomRenderer.emissiveEffect("broom_addon_wisps",
            BroomAddon.id("textures/block/evocation_broom.png"));
    private static final int BOOKMARK = 2, WISP = 3, EFFECT = 4, ARC = 5;
    private static final EnumMap<BroomVariant, BroomAnimation> LOOPS = new EnumMap<>(BroomVariant.class);
    private final int frames;
    private final float fps;
    private final List<Mesh> tracks = new ArrayList<>();
    private final List<List<Mesh>> arcs = new ArrayList<>();
    private final ResourceLocation texture;

    static void reload(ResourceManager resources) {
        for (var variant : List.of(BroomVariant.FIRE, BroomVariant.ICE, BroomVariant.LIGHTNING,
                BroomVariant.HOLY, BroomVariant.EVOCATION)) {
            var id = BroomAddon.id("models/entity/" + variant.id + "_flight.bin");
            try (var in = new DataInputStream(new BufferedInputStream(resources.open(id)))) {
                LOOPS.put(variant, new BroomAnimation(variant, in));
            } catch (IOException e) {
                throw new UncheckedIOException("Invalid animation " + id, e);
            }
        }
    }

    // BRM2 changes only the frame rate field from an unsigned byte to a float.
    // Electrical arcs change topology and only have geometry on the frames where they fire.
    private BroomAnimation(BroomVariant variant, DataInputStream in) throws IOException {
        texture = BroomAddon.id("textures/block/" + variant.id + ".png");
        int format = in.readInt();
        if (format != 0x42524d31 && format != 0x42524d32) throw new IOException("Unknown animation version");
        frames = in.readUnsignedShort();
        fps = format == 0x42524d31 ? in.readUnsignedByte() : in.readFloat();
        if (frames == 0 || !Float.isFinite(fps) || fps <= 0) throw new IOException("Invalid animation timing");
        int count = in.readUnsignedShort();
        for (int i = 0; i < frames; i++) arcs.add(new ArrayList<>());
        for (int i = 0; i < count; i++) tracks.add(new Mesh(in, frames + 1));
        for (int f = in.readUnsignedShort(); f != 65535; f = in.readUnsignedShort()) {
            arcs.get(f).add(new Mesh(in, 1));
        }
        if (in.read() != -1) throw new IOException("Trailing animation data");
    }

    static boolean has(BroomVariant variant) {
        return LOOPS.containsKey(variant);
    }

    static BroomAnimation get(BroomVariant variant) {
        return LOOPS.get(variant);
    }

    double frameAt(double ticks) {
        return ticks * fps / 20.0 % frames;
    }

    static void lights(BroomEntity broom, BroomLights lights, float strength) {
        var loop = get(broom.variant());
        if (loop == null) return;
        if (broom.variant() == BroomVariant.EVOCATION) {
            lights.add(0, .13, 1.03, 9);
            float escort = broom.escortStrength(1);
            for (int side : new int[]{-1, 1}) {
                var p = WispEscort.offset(side);
                lights.add(p.x*escort, Mth.lerp(escort, .13, p.y), Mth.lerp(escort, 1.03, p.z), 10*escort);
            }
        }
        int frame = (int) loop.frameAt(broom.tickCount);
        for (Mesh m : loop.tracks) {
            if (m.lantern && m.layer < EFFECT) {
                m.illuminate(lights, frame+1, strength, 14);
            } else if (strength > 0 && m.layer == EFFECT && !m.lantern) {
                m.illuminate(lights, frame+1, 1, strength * m.opacity[frame+1] * (m.bright ? 11 : 7));
            }
        }
        if (strength > 0) {
            for (Mesh m : loop.arcs.get(frame)) m.illuminate(lights, 0, 1, 14*strength);
        }
    }

    static void render(BroomEntity broom, float partialTick, PoseStack.Pose pose, MultiBufferSource buffers,
                       int light, boolean outline) {
        var loop = get(broom.variant());
        if (loop == null) return;
        float strength = broom.flightEffectStrength(partialTick);
        double time = loop.frameAt(broom.tickCount + (double) partialTick);
        int frame = (int) time;
        int next = (frame + 1) % loop.frames;
        float t = (float) (time - frame);
        VertexConsumer solid = buffers.getBuffer(RenderType.entityCutoutNoCull(loop.texture));
        for (Mesh m : loop.tracks) {
            if (m.layer >= EFFECT) continue;
            float amount = m.layer == BOOKMARK ? broom.bookmarkStrength(partialTick) : strength;
            m.sample(frame + 1, next + 1, t, amount);
            m.draw(pose, solid, m.layer == WISP || m.lantern ? LightTexture.FULL_BRIGHT : light, 1, false);
        }
        if (outline) {
            VertexConsumer border = buffers.getBuffer(RenderType.entityTranslucentCull(loop.texture));
            for (Mesh m : loop.tracks) {
                // Expanding the back of a turning sheet pushes it through its own front.
                if (m.layer < EFFECT && !m.sheet) m.draw(pose, border, light, .4F, true);
            }
        }
        float escort = broom.escortStrength(partialTick);
        if (broom.variant() == BroomVariant.EVOCATION && escort > 0) {
            var spirits = buffers.getBuffer(SPIRITS);
            for (Mesh m : loop.tracks) {
                if (m.layer != WISP) continue;
                m.sample(frame + 1, next + 1, t, escort);
                m.copies(pose, spirits, escort);
            }
        }
        if (strength == 0 && broom.variant() != BroomVariant.ICE) return;
        VertexConsumer glow = buffers.getBuffer(NatureBroomEffects.SWIRL);
        for (Mesh m : loop.tracks) {
            if (m.layer != EFFECT) continue;
            float alpha = m.lantern ? 1 : strength * Mth.lerp(t, m.opacity[frame+1], m.opacity[next+1]);
            if (alpha < .005F) continue;
            m.sample(frame + 1, next + 1, t, m.lantern ? strength : 1);
            m.draw(pose, glow, LightTexture.FULL_BRIGHT, alpha, false);
        }
        for (Mesh m : loop.arcs.get(frame)) {
            m.sample(0, 0, 0, 1);
            m.draw(pose, glow, LightTexture.FULL_BRIGHT, strength, false);
        }
    }

    private static final class Mesh {
        final int layer;
        final boolean sheet, lantern, bright, surfaceFlash;
        final int[] indices, attributes;
        final short[][] xyz;
        final float[] opacity;
        final Vector3f[] points;
        final Vector3f edge = new Vector3f(), normal = new Vector3f();

        Mesh(DataInputStream in, int frames) throws IOException {
            int flags = in.readUnsignedByte();
            layer = flags & 15;
            sheet = (flags & 16) != 0;
            lantern = (flags & 32) != 0;
            bright = (flags & 64) != 0;
            surfaceFlash = (flags & 128) != 0;
            points = new Vector3f[in.readUnsignedShort()];
            for (int i = 0; i < points.length; i++) points[i] = new Vector3f();
            indices = new int[in.readUnsignedShort()*3];
            attributes = new int[indices.length];
            for (int i = 0; i < indices.length; i++) {
                indices[i] = in.readUnsignedShort();
                attributes[i] = in.readInt();
                if (indices[i] >= points.length) throw new IOException("Invalid triangle");
            }
            xyz = new short[frames][points.length*3];
            opacity = new float[frames];
            for (int f = 0; f < frames; f++) {
                opacity[f] = layer == ARC ? 1 : in.readUnsignedByte()/255F;
                for (int j = 0; j < xyz[f].length; j++) xyz[f][j] = in.readShort();
            }
        }

        // Use the animation itself to locate moving lights, including when off screen.
        void illuminate(BroomLights lights, int frame, float amount, float brightness) {
            if (brightness < .5F) return;
            short[] p = xyz[frame];
            double x = 0, y = 0, z = 0;
            boolean visible = false;
            for (int i = 0; i < p.length; i += 3) {
                visible |= p[i] != p[0] || p[i+1] != p[1] || p[i+2] != p[2];
                x += Mth.lerp(amount, xyz[0][i], p[i]);
                y += Mth.lerp(amount, xyz[0][i+1], p[i+1]);
                z += Mth.lerp(amount, xyz[0][i+2], p[i+2]);
            }
            double scale = 1.0 / (8192 * points.length);
            if (visible) lights.add(x*scale, y*scale, z*scale, brightness);
        }

        void sample(int a, int b, float t, float strength) {
            for (int i = 0; i < points.length; i++) {
                for (int axis = 0; axis < 3; axis++) {
                    int j = i*3 + axis;
                    float value = Mth.lerp(t, xyz[a][j], xyz[b][j]);
                    points[i].setComponent(axis, Mth.lerp(strength, xyz[0][j], value) / 8192F);
                }
            }
        }

        void copies(PoseStack.Pose pose, VertexConsumer out, float strength) {
            for (int side : new int[]{1, -1}) {
                var off = WispEscort.offset(side).subtract(0, .13, 1.03).scale(strength);
                for (Vector3f p : points) p.add((float) off.x, (float) off.y, (float) off.z);
                draw(pose, out, LightTexture.FULL_BRIGHT, .78F * strength, false);
                for (Vector3f p : points) p.sub((float) off.x, (float) off.y, (float) off.z);
            }
        }

        void draw(PoseStack.Pose pose, VertexConsumer out, int light, float alpha, boolean outline) {
            for (int tri = 0; tri < indices.length; tri += 3) {
                Vector3f a = points[indices[tri]];
                points[indices[tri+1]].sub(a, normal);
                normal.cross(points[indices[tri+2]].sub(a, edge));
                if (normal.lengthSquared() < 1E-18F) continue;
                // The emissive shader still applies directional shading. Match the flame cards
                // so that a pulse lights both sides of the hoop or cloud equally at equal opacity.
                if (surfaceFlash) normal.set(0, 1, 0);
                else normal.normalize();
                for (int corner = 0; corner < 4; corner++) {
                    int i = tri + (outline ? Math.max(2-corner, 0) : Math.min(corner, 2));
                    Vector3f p = points[indices[i]];
                    int attr = attributes[i];
                    if (outline) {
                        out.addVertex(pose, p.x*1.016F, .25F+(p.y-.25F)*1.018F, -.088F+(p.z+.088F)*1.005F)
                                .setColor(0, 0, 0, 102).setUv((attr >>> 16)/65535F, (attr & 65535)/65535F);
                    } else if (layer >= EFFECT) {
                        out.addVertex(pose, p.x, p.y, p.z)
                                .setColor(attr >>> 24, attr >> 16 & 255, attr >> 8 & 255, Math.round((attr & 255)*alpha))
                                .setUv(.5F, .5F);
                    } else {
                        out.addVertex(pose, p.x, p.y, p.z).setColor(255, 255, 255, Math.round(255*alpha))
                                .setUv((attr >>> 16)/65535F, (attr & 65535)/65535F);
                    }
                    out.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, normal.x, normal.y, normal.z);
                }
            }
        }
    }
}

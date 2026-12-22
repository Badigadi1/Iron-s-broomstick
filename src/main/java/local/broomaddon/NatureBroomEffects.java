package local.broomaddon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

final class NatureBroomEffects {
    static final RenderType SWIRL = BroomRenderer.emissiveEffect("broom_addon_nature",
            ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
    private static final ResourceLocation FLIGHT = BroomAddon.id("models/entity/nature_broom_flight.bin");
    private static final int FRAMES = 240;
    private static final int STRIDE = 13; // 3x4 transform and glow radius
    private static Track[] tracks = new Track[0];

    private NatureBroomEffects() {}

    // Format written by export_nature_broom.py. Meshes stay local to each leaf, body or wing.
    static void reload(ResourceManager resources) {
        Track[] loaded = new Track[24 + 14 * 3];
        try (var in = new DataInputStream(new BufferedInputStream(resources.open(FLIGHT)))) {
            for (int i = 0; i < loaded.length; i++) {
                int glow = color(in);
                int[] colors = new int[in.readUnsignedShort()];
                float[] vertices = new float[colors.length * 9];
                for (int t = 0; t < colors.length; t++) {
                    colors[t] = color(in);
                    for (int j = 0; j < 9; j++) {
                        vertices[t * 9 + j] = in.readShort() / 131072F;
                    }
                }
                float[] frames = new float[FRAMES * STRIDE];
                for (int j = 0; j < frames.length; j++) {
                    frames[j] = in.readShort() / 8192F;
                }
                loaded[i] = new Track(glow, colors, vertices, frames);
            }
            if (in.read() != -1) throw new IOException("Unexpected trailing frame data");
            tracks = loaded;
        } catch (IOException e) {
            throw new UncheckedIOException("Invalid animation " + FLIGHT, e);
        }
    }

    private static int color(DataInputStream in) throws IOException {
        return in.readUnsignedByte() << 16 | in.readUnsignedByte() << 8 | in.readUnsignedByte();
    }

    private record Track(int glow, int[] colors, float[] vertices, float[] frames) {}

    static void lights(BroomEntity broom, BroomLights lights, float strength) {
        if (strength == 0) return;
        int i = (int) (broom.tickCount % 160 * 1.5) * STRIDE;
        for (Track track : tracks) {
            if (track.glow == 0 || track.frames[i+12] <= 0) continue;
            lights.add(track.frames[i+3], track.frames[i+7], track.frames[i+11], 8*strength);
        }
    }

    static void render(BroomEntity broom, float yaw, float partialTick, PoseStack.Pose pose,
                       MultiBufferSource buffers, Camera camera) {
        float frame = ((broom.tickCount % 160 + partialTick) * 1.5F) % FRAMES;
        int from = (int) frame * STRIDE;
        int to = (from + STRIDE) % (FRAMES * STRIDE);
        float fraction = frame - (int) frame;
        float[] m = new float[STRIDE];
        Vector3f right = new Vector3f(1, 0, 0).rotate(camera.rotation()).rotateY(yaw * Mth.DEG_TO_RAD);
        Vector3f up = new Vector3f(0, 1, 0).rotate(camera.rotation()).rotateY(yaw * Mth.DEG_TO_RAD);
        VertexConsumer out = buffers.getBuffer(SWIRL);
        for (Track track : tracks) {
            for (int i = 0; i < STRIDE; i++) {
                m[i] = Mth.lerp(fraction, track.frames[from + i], track.frames[to + i]);
            }
            if (m[0] == 0 && m[1] == 0 && m[2] == 0) continue;
            for (int t = 0; t < track.colors.length; t++) {
                for (int corner = 0; corner < 4; corner++) {
                    int j = t * 9 + Math.min(corner, 2) * 3;
                    float x = track.vertices[j], y = track.vertices[j+1], z = track.vertices[j+2];
                    vertex(pose, out, m[0]*x + m[1]*y + m[2]*z + m[3],
                            m[4]*x + m[5]*y + m[6]*z + m[7],
                            m[8]*x + m[9]*y + m[10]*z + m[11], track.colors[t], 255);
                }
            }
            if (track.glow != 0) {
                // A camera-facing halo fades from the luminous abdomen to its rim.
                for (int i = 0; i < 8; i++) {
                    vertex(pose, out, m[3], m[7], m[11], track.glow, 115);
                    for (int j = i; j <= i + 1; j++) {
                        float dx = m[12] * Mth.cos(j * Mth.PI / 4);
                        float dy = m[12] * Mth.sin(j * Mth.PI / 4);
                        vertex(pose, out, m[3] + dx*right.x + dy*up.x, m[7] + dx*right.y + dy*up.y,
                                m[11] + dx*right.z + dy*up.z, track.glow, 0);
                    }
                    vertex(pose, out, m[3], m[7], m[11], track.glow, 115);
                }
            }
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z, int rgb, int alpha) {
        out.addVertex(pose, x, y, z).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha)
                .setUv(.5F, .5F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0, 1, 0);
    }
}

package local.broomaddon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

final class BloodBroomEffects {
    static final RenderType WIND = BroomRenderer.emissiveEffect("broom_addon_soul_wind",
            BroomAddon.id("textures/entity/blood_broom_wind.png"));
    // Same transform as export_blood_broom.py, applied once to the whole draw.
    private static final float TILT = (float) (-.18 + Math.toRadians(10));
    private static final float WIDTH = 2048;
    private static final float HEIGHT = 368;
    // Render-thread scratch state. Sampled directly from the current entity on every draw.
    private static final SoulWind FLOW = new SoulWind();

    private BloodBroomEffects() {}

    static void render(BroomEntity broom, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, Camera camera) {
        Vector3f right = sourceAxis(new Vector3f(1, 0, 0), camera, yaw);
        Vector3f up = sourceAxis(new Vector3f(0, 1, 0), camera, yaw);
        FLOW.sample((broom.tickCount % SoulWind.TICKS) + (double) partialTick, right, up);
        VertexConsumer out = buffers.getBuffer(WIND);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.translate(0, 13.3 / 16, -1.45 / 16);
        pose.scale(.0625F, .0625F, .0625F);
        pose.mulPose(Axis.XP.rotation(-TILT));
        PoseStack.Pose local = pose.last();
        eye(local, out, -.964F);
        eye(local, out, .964F);
        for (int layer = 0; layer < FLOW.strips.length; layer++) {
            strip(local, out, FLOW.strips[layer], FLOW.tiles[layer]);
        }
        for (SoulWind.Sprite face : FLOW.faces) {
            billboard(local, out, right, up, face, true);
        }
        for (SoulWind.Sprite mote : FLOW.motes) {
            billboard(local, out, right, up, mote, false);
        }
        pose.popPose();
    }

    // The original eyes remain on the stationary OBJ. These full-bright layers
    // follow the two sockets in model space and use the white strip of the atlas.
    private static void eye(PoseStack.Pose pose, VertexConsumer out, float x) {
        float z = -3.873F;
        float y = 17.045F;
        for (int i = 0; i < 4; i++) {
            eyeCorner(pose, out, x, y, z, .15F, i, 0xe6ffca, 1);
        }
        for (int i = 0; i < 4; i++) {
            int next = (i + 1) & 3;
            eyeCorner(pose, out, x, y, z, .15F, i, 0xe6ffca, 1);
            eyeCorner(pose, out, x, y, z, .15F, next, 0xe6ffca, 1);
            eyeCorner(pose, out, x, y, z, .44F, next, 0x54ff30, 1);
            eyeCorner(pose, out, x, y, z, .44F, i, 0x54ff30, 1);
            eyeCorner(pose, out, x, y, z, .44F, i, 0x54ff30, .68F);
            eyeCorner(pose, out, x, y, z, .44F, next, 0x54ff30, .68F);
            eyeCorner(pose, out, x, y, z, .88F, next, 0x36ff21, 0);
            eyeCorner(pose, out, x, y, z, .88F, i, 0x36ff21, 0);
        }
    }

    private static void eyeCorner(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                                  float radius, int corner, int rgb, float alpha) {
        vertex(pose, out, x + (corner == 1 || corner == 2 ? radius : -radius), y,
                z + (corner < 2 ? -radius : radius), .5F, 364F / HEIGHT, rgb, alpha);
    }

    private static Vector3f sourceAxis(Vector3f v, Camera camera, float yaw) {
        v.rotate(camera.rotation()).rotateY(yaw * Mth.DEG_TO_RAD).rotateX(TILT);
        return v.set(-v.x, v.z, v.y);
    }

    // Increasing U runs from the skull to the wake. Each strip uses one 256x40 tile.
    private static void strip(PoseStack.Pose pose, VertexConsumer out, SoulWind.Sample[] line, int tile) {
        float x = 256 * (tile % 8) + .1F;
        float top = (40 * (tile / 8) + .1F) / HEIGHT;
        float bottom = top + 39.8F / HEIGHT;
        float u = x / WIDTH;
        for (int j = 1; j <= SoulWind.STEPS; j++) {
            float end = (x + 255.8F * j / SoulWind.STEPS) / WIDTH;
            edge(pose, out, line[j - 1], 1, u, top);
            edge(pose, out, line[j - 1], -1, u, bottom);
            edge(pose, out, line[j], -1, end, bottom);
            edge(pose, out, line[j], 1, end, top);
            u = end;
        }
    }

    private static void edge(PoseStack.Pose pose, VertexConsumer out, SoulWind.Sample p, float sign, float u, float v) {
        vertex(pose, out, p.center.x + p.span.x * sign, p.center.y + p.span.y * sign,
                p.center.z + p.span.z * sign, u, v, 0xffffff, p.alpha);
    }

    private static void billboard(PoseStack.Pose pose, VertexConsumer out, Vector3f right, Vector3f up,
                                  SoulWind.Sprite s, boolean mask) {
        if (s.alpha < 1 / 255F) return;
        float sin = Mth.sin(s.angle);
        float cos = Mth.cos(s.angle);
        float x = s.width * (mask ? -.21F : -.5F);
        float y = s.height * (mask ? -.445F : -.5F);
        float u = mask ? (64 * s.tile + .025F) / WIDTH : .5F;
        float v = mask ? 320.025F / HEIGHT : 364F / HEIGHT;
        float end = mask ? u + 63.95F / WIDTH : u;
        float bottom = mask ? 359.975F / HEIGHT : v;
        corner(pose, out, s, right, up, cos, sin, x, y, u, bottom);
        corner(pose, out, s, right, up, cos, sin, x + s.width, y, end, bottom);
        corner(pose, out, s, right, up, cos, sin, x + s.width, y + s.height, end, v);
        corner(pose, out, s, right, up, cos, sin, x, y + s.height, u, v);
    }

    private static void corner(PoseStack.Pose pose, VertexConsumer out, SoulWind.Sprite s, Vector3f right, Vector3f up,
                               float cos, float sin, float x, float y, float u, float v) {
        float dx = x * cos - y * sin;
        float dy = x * sin + y * cos;
        vertex(pose, out, s.center.x + right.x * dx + up.x * dy, s.center.y + right.y * dx + up.y * dy,
                s.center.z + right.z * dx + up.z * dy, u, v, s.rgb, s.alpha);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, int rgb, float alpha) {
        // The emissive shader still mixes directional light. An upward normal
        // keeps the eyes and wind luminous as the rider looks around.
        out.addVertex(pose, -x, z, y).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, Math.round(255 * alpha))
                .setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0, 1, 0);
    }
}

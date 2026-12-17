package local.broomaddon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class FireBroomEffects {
    private static final ResourceLocation TEXTURE = BroomAddon.id("textures/entity/fire_broom_fx.png");
    private static final RenderType FLAME_RENDER_TYPE = BroomRenderer.emissiveEffect("broom_addon_flame", TEXTURE);
    // Each 128x160 frame holds eight wake layers, three end-on views and the four candle planes.
    private static final Strip[] LAYERS = {
        wake(0, 0, -.644, .254, 0, -2.085, .319, 0, .607),
        wake(1, 0, -.729, .238, .016, -1.98, .288, .514, .025),
        wake(2, .01, -.801, .298, .092, -1.925, .443, .247, .311),
        wake(3, -.025, -.773, .295, -.097, -1.876, .422, -.267, .289),
        wake(4, .041, -.762, .225, .164, -1.759, .183, .144, -.27),
        wake(5, -.04, -.719, .233, -.182, -1.674, .194, -.138, -.283),
        wake(6, .036, -.707, .323, .098, -1.668, .482, .055, .229),
        wake(7, -.018, -.72, .18, -.037, -1.785, .132, .02, .212),
        candle(0, -.009, 1.007, .5468, .078),
        candle(1, -.009, 1.007, .5468, .078),
        candle(2, .013, 1.097, .6048, .084),
        candle(3, .013, 1.097, .6048, .084)
    };
    private static final Strip[] CORES = {
        core(0, -.24, .24, -1.178, .261, .49),
        core(1, -.221, .221, -1.395, .288, .468),
        core(2, -.141, .161, -1.611, .302, .321)
    };

    private FireBroomEffects() {}

    // Local Blender coordinates become (-x, z, y) after the OBJ item transform.
    private static Strip wake(int i, double x, double y, double z, double ex, double ey, double ez, double dx, double dz) {
        return new Strip(new Vec3(-x, z, y), new Vec3(-ex, ez, ey), new Vec3(-dx, dz, 0),
                64 * (i % 2), 32 * (i / 2), 64, 32);
    }

    private static Strip core(int i, double left, double right, double y, double z, double height) {
        return new Strip(new Vec3(-left, z, y), new Vec3(-right, z, y), new Vec3(0, height, 0), 28 * i, 128, 28, 28);
    }

    private static Strip candle(int i, double x, double y, double z, double height) {
        return new Strip(new Vec3(-x, z, y), new Vec3(-x, z + height, y),
                i % 2 == 0 ? new Vec3(0, 0, .048) : new Vec3(-.046, 0, 0),
                84 + 14 * (i % 2), 128 + 9 * (i / 2), 14, 9, true);
    }

    static void render(BroomEntity broom, float yaw, float partialTick, PoseStack.Pose pose, MultiBufferSource buffers, Vec3 camera) {
        int frame = (int) (((broom.tickCount % 80) + partialTick) * 1.2) % 96;
        int x = (frame % 12) * 128;
        int y = (frame / 12) * 160;
        VertexConsumer vertices = buffers.getBuffer(FLAME_RENDER_TYPE);
        for (Strip layer : LAYERS) {
            layer.draw(pose, vertices, x, y, 255);
        }
        // Looking down the shaft, the long ribbons appear edge-on.
        Vec3 forward = Vec3.directionFromRotation(0, yaw);
        Vec3 view = camera.subtract(broom.getPosition(partialTick)).add(forward.scale(1.35)).add(0, -.27, 0).normalize();
        int alpha = (int) (255 * Mth.clamp((Math.abs(forward.dot(view)) - .755) * 5.24, 0, 1));
        if (alpha > 0) {
            for (Strip core : CORES) {
                core.draw(pose, vertices, x, y, alpha);
            }
        }
    }

    private record Strip(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int u, int v, int width, int height, boolean verticalUv) {
        Strip(Vec3 start, Vec3 end, Vec3 span, int u, int v, int w, int h) {
            this(start, end, span, u, v, w, h, false);
        }

        Strip(Vec3 start, Vec3 end, Vec3 span, int u, int v, int w, int h, boolean verticalUv) {
            this(start.subtract(span.scale(.5)), end.subtract(span.scale(.5)),
                    end.add(span.scale(.5)), start.add(span.scale(.5)), u, v, w, h, verticalUv);
        }

        void draw(PoseStack.Pose pose, VertexConsumer out, int x, int y, int alpha) {
            float left = (x + u + .1F) / 1536;
            float right = (x + u + width - .1F) / 1536;
            float top = (y + v + .1F) / 1280;
            float bottom = (y + v + height - .1F) / 1280;
            vertex(pose, out, a, left, bottom, alpha);
            // Candle start/end follow height, while wake start/end follow the horizontal tile axis.
            vertex(pose, out, b, verticalUv ? left : right, verticalUv ? top : bottom, alpha);
            vertex(pose, out, c, right, top, alpha);
            vertex(pose, out, d, verticalUv ? right : left, verticalUv ? bottom : top, alpha);
        }

        private static void vertex(PoseStack.Pose pose, VertexConsumer out, Vec3 pos, float u, float v, int alpha) {
            out.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z)
                    .setColor(255, 255, 255, alpha).setUv(u, v)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
        }
    }
}

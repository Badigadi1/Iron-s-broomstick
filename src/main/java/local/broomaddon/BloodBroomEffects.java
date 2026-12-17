package local.broomaddon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

final class BloodBroomEffects {
    private static final ResourceLocation SOULS = BroomAddon.id("textures/entity/blood_broom_souls.png");
    private static final RenderType SOUL_RENDER_TYPE = BroomRenderer.emissiveEffect("broom_addon_souls", SOULS);

    static void render(BroomEntity broom, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, Camera camera) {
        VertexConsumer out = buffers.getBuffer(SOUL_RENDER_TYPE);
        float time = broom.tickCount % 320 + partialTick;
        float sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
        float cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        boolean flip = Mth.sin((yaw - camera.getYRot()) * Mth.DEG_TO_RAD) > 0;
        for (int i = 0; i < 5; i++) {
            // Stagger the wisps from the skull to the trailing edge of the blade.
            float age = (time / 32 + i * 0.2F) % 1;
            float angle = time * Mth.TWO_PI / 40 + i * 2.4F;
            float side = Mth.cos(angle) * 0.44F;
            float height = (float) broom.variant().seatHeight() + Mth.sin(angle) * 0.32F + age * 0.08F;
            float along = 0.95F - age * 2.95F;
            pose.pushPose();
            pose.translate(cos * side - sin * along, height, sin * side + cos * along);
            pose.mulPose(camera.rotation());
            int frame = ((int) time + i * 7) % 32;
            float u = (frame % 8) * 64;
            float v = (frame / 8) * 40;
            float left = (u + (flip ? 63.5F : 0.5F)) / 512;
            float right = (u + (flip ? 0.5F : 63.5F)) / 512;
            float top = (v + 0.5F) / 160;
            float bottom = (v + 39.5F) / 160;
            int alpha = (int) (255 * Math.min(1, 5 * Math.min(age, 1 - age)));
            vertex(out, pose.last(), -0.24F, -0.15F, left, bottom, alpha);
            vertex(out, pose.last(), 0.24F, -0.15F, right, bottom, alpha);
            vertex(out, pose.last(), 0.24F, 0.15F, right, top, alpha);
            vertex(out, pose.last(), -0.24F, 0.15F, left, top, alpha);
            pose.popPose();
        }
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float u, float v, int alpha) {
        out.addVertex(pose, x, y, 0).setColor(255, 255, 255, alpha).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, 1);
    }
}

package local.broomaddon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;

public final class BroomRenderer extends EntityRenderer<BroomEntity> {
    private final ItemRenderer itemRenderer;
    private final EnumMap<BroomVariant, ItemStack> items = new EnumMap<>(BroomVariant.class);

    // Depth keeps later water/cloud passes behind the effects. Fabulous! needs the entity target.
    static RenderType emissiveEffect(String name, ResourceLocation texture) {
        return RenderType.create(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true, true,
                RenderType.CompositeState.builder()
                        .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                        .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                        .setOverlayState(RenderStateShard.OVERLAY)
                        .setOutputState(RenderStateShard.ITEM_ENTITY_TARGET)
                        .createCompositeState(false));
    }

    public BroomRenderer(EntityRendererProvider.Context context) {
        super(context);
        itemRenderer = context.getItemRenderer();
        for (BroomVariant variant : BroomVariant.values()) {
            items.put(variant, new ItemStack(BuiltInRegistries.ITEM.get(BroomAddon.id(variant.id))));
        }
        shadowRadius = 0.32F;
    }

    @Override
    public boolean shouldRender(BroomEntity broom, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z) {
        if (BroomAnimation.has(broom.variant())) {
            return broom.shouldRender(x, y, z) && frustum.isVisible(broom.boundsWithParts().inflate(2.5));
        }
        if (broom.variant() == BroomVariant.NATURE) {
            return broom.shouldRender(x, y, z) && frustum.isVisible(broom.boundsWithParts().inflate(1.05));
        }
        if (broom.variant() == BroomVariant.BLOOD) {
            return broom.shouldRender(x, y, z) && frustum.isVisible(broom.boundsWithParts().inflate(0.85));
        }
        double limit = broom.variant() == BroomVariant.FIRE ? 2.25 : 1.5;
        return broom.shouldRender(x, y, z) && frustum.isVisible(new AABB(broom.getX() - limit, broom.getY(), broom.getZ() - limit,
                broom.getX() + limit, broom.getY() + 0.75, broom.getZ() + limit));
    }

    @Override
    public void render(BroomEntity broom, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        float heading = Mth.rotLerp(partialTick, broom.yRotO, broom.getYRot());
        pose.mulPose(Axis.YP.rotationDegrees(-heading));
        pose.pushPose();
        pose.translate(0, 0.5, 0);
        Minecraft client = Minecraft.getInstance();
        BakedModel model = client.getModelManager().getModel(BroomClient.model(broom.variant()));
        itemRenderer.render(items.get(broom.variant()), ItemDisplayContext.NONE, false, pose, buffers, light, OverlayTexture.NO_OVERLAY, model);
        boolean outline = client.screen == null && client.player != null && !client.player.isSpectator() && client.player.getVehicle() != broom
                && client.crosshairPickEntity instanceof BroomHitbox hitbox && hitbox.getParent() == broom;
        if (outline) {
            drawOutline(model, pose, buffers.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS)));
        }
        pose.popPose();
        float strength = broom.flightEffectStrength(partialTick);
        BroomAnimation.render(broom, partialTick, pose.last(), buffers, light, outline);
        if (strength > 0) {
            MultiBufferSource effects = fadeEffects(buffers, strength);
            var camera = entityRenderDispatcher.camera;
            switch (broom.variant()) {
                case FIRE -> FireBroomEffects.render(broom, heading, partialTick, pose.last(), effects, camera.getPosition());
                case NATURE -> NatureBroomEffects.render(broom, heading, partialTick, pose.last(), effects, camera);
                case BLOOD -> BloodBroomEffects.render(broom, heading, partialTick, pose, effects, camera);
            }
        }
        pose.popPose();
        super.render(broom, yaw, partialTick, pose, buffers, light);
    }

    private static MultiBufferSource fadeEffects(MultiBufferSource buffers, float strength) {
        if (strength == 1) return buffers;
        // Preserve the relative opacity of every effect layer, including eyes and halos.
        return type -> new VertexConsumerWrapper(buffers.getBuffer(type)) {
            @Override
            public VertexConsumer setColor(int r, int g, int b, int a) {
                return super.setColor(r, g, b, Math.round(a * strength));
            }
        };
    }

    private static void drawOutline(BakedModel model, PoseStack pose, VertexConsumer consumer) {
        // The translucent, enlarged back faces show only outside the depth-tested model.
        pose.pushPose();
        pose.translate(-0.5, -0.5, -0.5);
        RandomSource random = RandomSource.create(42);
        for (Direction side : Direction.values()) {
            random.setSeed(42);
            for (BakedQuad quad : model.getQuads(null, side, random, ModelData.EMPTY, null)) {
                drawBackFace(quad, pose.last(), consumer);
            }
        }
        random.setSeed(42);
        for (BakedQuad quad : model.getQuads(null, null, random, ModelData.EMPTY, null)) {
            drawBackFace(quad, pose.last(), consumer);
        }
        pose.popPose();
    }

    private static void drawBackFace(BakedQuad quad, PoseStack.Pose pose, VertexConsumer consumer) {
        int[] data = quad.getVertices();
        Direction normal = quad.getDirection().getOpposite();
        for (int corner = 3; corner >= 0; corner--) {
            int position = corner * IQuadTransformer.STRIDE + IQuadTransformer.POSITION;
            int uv = corner * IQuadTransformer.STRIDE + IQuadTransformer.UV0;
            float x = 0.5F + (Float.intBitsToFloat(data[position]) - 0.5F) * 1.016F;
            float y = 0.25F + (Float.intBitsToFloat(data[position + 1]) - 0.25F) * 1.018F;
            float z = 0.412F + (Float.intBitsToFloat(data[position + 2]) - 0.412F) * 1.005F;
            consumer.addVertex(pose, x, y, z)
                    .setColor(0, 0, 0, 102)
                    .setUv(Float.intBitsToFloat(data[uv]), Float.intBitsToFloat(data[uv + 1]))
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(pose, normal.getStepX(), normal.getStepY(), normal.getStepZ());
        }
    }

    @Override
    public ResourceLocation getTextureLocation(BroomEntity broom) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}

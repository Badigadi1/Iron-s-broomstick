package local.broomaddon;

import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.event.RegisterRenderBuffersEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = BroomAddon.MOD_ID, value = Dist.CLIENT)
public final class BroomClient {
    private static final EnumMap<BroomVariant, ModelResourceLocation> MODELS = new EnumMap<>(BroomVariant.class);

    static ModelResourceLocation model(BroomVariant variant) {
        return MODELS.get(variant);
    }

    @EventBusSubscriber(modid = BroomAddon.MOD_ID, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void registerLights(RegisterParticleProvidersEvent event) {
            event.registerSpecial(BroomAddon.EMBER.get(), BroomLights.particle(ParticleTypes.SMALL_FLAME, 6));
            event.registerSpecial(BroomAddon.WISP_SHOT.get(), BroomLights.particle(ParticleTypes.GLOW, 8));
            event.registerSpecial(BroomAddon.DISCHARGE.get(), BroomLights.particle(ParticleTypes.ELECTRIC_SPARK, 11));
        }

        @SubscribeEvent
        public static void registerEffectBuffers(RegisterRenderBuffersEvent event) {
            // Draw all fading layers after the solid OBJ so they cannot punch holes in it.
            event.registerRenderBuffer(FireBroomEffects.FLAME_RENDER_TYPE);
            event.registerRenderBuffer(BloodBroomEffects.WIND);
            event.registerRenderBuffer(BroomAnimation.SPIRITS);
            event.registerRenderBuffer(NatureBroomEffects.SWIRL);
        }

        @SubscribeEvent
        public static void registerFlight(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) NatureBroomEffects::reload);
            event.registerReloadListener((ResourceManagerReloadListener) BroomAnimation::reload);
        }

        @SubscribeEvent
        public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(BroomAddon.BROOM_ENTITY.get(), BroomRenderer::new);
        }

        @SubscribeEvent
        public static void registerModel(ModelEvent.RegisterAdditional event) {
            for (BroomVariant variant : BroomVariant.values()) {
                var location = ModelResourceLocation.standalone(BroomAddon.id("entity/" + variant.id));
                MODELS.put(variant, location);
                event.register(location);
            }
        }
    }

    @SubscribeEvent
    public static void hideRiderFire(RenderBlockScreenEffectEvent event) {
        if (event.getOverlayType() == RenderBlockScreenEffectEvent.OverlayType.FIRE && BroomEntity.protects(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        BroomLights.tick(client);
        var player = client.player;
        if (player == null || !(player.getVehicle() instanceof BroomEntity)) {
            return;
        }

        int flags = 0;
        if (client.screen == null) {
            if (client.options.keyUp.isDown()) flags |= BroomInput.FORWARD;
            if (client.options.keyDown.isDown()) flags |= BroomInput.REVERSE;
            if (client.options.keyJump.isDown()) flags |= BroomInput.ASCEND;
            if (client.options.keySprint.isDown()) flags |= BroomInput.DESCEND;
            if (client.options.keyLeft.isDown()) flags |= BroomInput.TURN_LEFT;
            if (client.options.keyRight.isDown()) flags |= BroomInput.TURN_RIGHT;
        }
        PacketDistributor.sendToServer(new BroomInput((byte) flags));
    }

    @SubscribeEvent
    public static void keepMouseLookImmediate(ViewportEvent.ComputeCameraAngles event) {
        if (event.getCamera().getEntity() instanceof LocalPlayer player && player.getVehicle() instanceof BroomEntity) {
            // Match normal on-foot mouse look while Camera interpolates the seat position.
            event.setYaw(player.getYRot());
            if (!event.getCamera().isDetached()) {
                // ItemInHandRenderer subtracts the interpolated bob angles from the view angles.
                // Mounted yaw interpolates the head, not the mouse angle used by the camera.
                player.yBobO = player.getViewYRot(0);
                player.yBob = player.getViewYRot(1);
                player.xBobO = player.getViewXRot(0);
                player.xBob = player.getViewXRot(1);
            }
        }
    }

    private BroomClient() {
    }
}

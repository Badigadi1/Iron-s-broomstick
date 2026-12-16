package local.broomaddon;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = BroomAddon.MOD_ID, value = Dist.CLIENT)
public final class BroomClient {
    static final ModelResourceLocation MODEL = ModelResourceLocation.standalone(BroomAddon.id("entity/witch_broom"));
    private static final KeyMapping FREE_LOOK = new KeyMapping("key.broom_addon.free_look", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, "key.categories.movement");
    private static boolean wasLookingAround;

    @EventBusSubscriber(modid = BroomAddon.MOD_ID, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void registerKey(RegisterKeyMappingsEvent event) {
            event.register(FREE_LOOK);
        }

        @SubscribeEvent
        public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(BroomAddon.BROOM_ENTITY.get(), BroomRenderer::new);
        }

        @SubscribeEvent
        public static void registerModel(ModelEvent.RegisterAdditional event) {
            event.register(MODEL);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !(client.player.getVehicle() instanceof BroomEntity broom)) {
            wasLookingAround = false;
            return;
        }

        boolean freeLook = FREE_LOOK.isDown();
        if (!freeLook) {
            float offset = wasLookingAround ? 0 : Mth.wrapDegrees(client.player.getYRot() - broom.getYRot());
            client.player.setYRot(broom.getYRot() + Mth.clamp(offset, -35.0F, 35.0F));
        }
        wasLookingAround = freeLook;

        int flags = BroomInput.FREE_LOOK;
        if (client.screen == null) {
            flags = freeLook ? BroomInput.FREE_LOOK : 0;
            if (client.options.keyUp.isDown()) flags |= BroomInput.FORWARD;
            if (client.options.keyDown.isDown()) flags |= BroomInput.REVERSE;
            if (client.options.keyJump.isDown()) flags |= BroomInput.ASCEND;
            if (client.options.keySprint.isDown()) flags |= BroomInput.DESCEND;
        }
        PacketDistributor.sendToServer(new BroomInput((byte) flags, client.player.getYRot()));
    }

    @SubscribeEvent
    public static void limitMouseSensitivity(CalculatePlayerTurnEvent event) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.getVehicle() instanceof BroomEntity && !FREE_LOOK.isDown()) {
            event.setMouseSensitivity(event.getMouseSensitivity() * 0.6);
        }
    }

    @SubscribeEvent
    public static void followBroom(ViewportEvent.ComputeCameraAngles event) {
        if (event.getCamera().getEntity() instanceof LocalPlayer player
                && player.getVehicle() instanceof BroomEntity broom && !FREE_LOOK.isDown()) {
            float yaw = Mth.rotLerp((float) event.getPartialTick(), broom.yRotO, broom.getYRot());
            float offset = Mth.wrapDegrees(event.getYaw() - yaw);
            event.setYaw(yaw + Mth.clamp(offset, -BroomEntity.TURN_PER_TICK, BroomEntity.TURN_PER_TICK));
        }
    }

    private BroomClient() {
    }
}

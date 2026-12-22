package local.broomaddon;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(BroomAddon.MOD_ID)
public final class BroomAddon {
    public static final String MOD_ID = "broom_addon";

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, MOD_ID);
    static final DeferredHolder<ParticleType<?>, SimpleParticleType> EMBER = PARTICLES.register("ember", () -> new SimpleParticleType(false));
    static final DeferredHolder<ParticleType<?>, SimpleParticleType> WISP_SHOT = PARTICLES.register("wisp_shot", () -> new SimpleParticleType(false));
    static final DeferredHolder<ParticleType<?>, SimpleParticleType> DISCHARGE = PARTICLES.register("discharge", () -> new SimpleParticleType(false));
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final DeferredItem<Item> ENCHANTED_WHEAT = ITEMS.registerSimpleItem("enchanted_wheat");
    public static final DeferredItem<Item> MAGIC_STICK = ITEMS.registerSimpleItem("magic_stick");
    public static final DeferredItem<BroomItem> BROOM = registerBroom(BroomVariant.MAGIC);
    public static final DeferredItem<BroomItem> FIRE_BROOM = registerBroom(BroomVariant.FIRE);
    public static final DeferredItem<BroomItem> BLOOD_BROOM = registerBroom(BroomVariant.BLOOD);
    public static final DeferredItem<BroomItem> NATURE_BROOM = registerBroom(BroomVariant.NATURE);
    public static final DeferredItem<BroomItem> ICE_BROOM = registerBroom(BroomVariant.ICE);
    public static final DeferredItem<BroomItem> LIGHTNING_BROOM = registerBroom(BroomVariant.LIGHTNING);
    public static final DeferredItem<BroomItem> HOLY_BROOM = registerBroom(BroomVariant.HOLY);
    public static final DeferredItem<BroomItem> EVOCATION_BROOM = registerBroom(BroomVariant.EVOCATION);

    private static DeferredItem<BroomItem> registerBroom(BroomVariant variant) {
        return ITEMS.registerItem(variant.id, properties -> new BroomItem(properties, variant), new Item.Properties().stacksTo(1));
    }

    static {
        CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.broom_addon.main"))
                .icon(() -> new ItemStack(ENCHANTED_WHEAT.get()))
                .displayItems((parameters, output) -> ITEMS.getEntries().forEach(item -> output.accept(item.get())))
                .build());
    }

    public static final DeferredHolder<EntityType<?>, EntityType<BroomEntity>> BROOM_ENTITY = ENTITIES.register("witch_broom",
            () -> EntityType.Builder.<BroomEntity>of(BroomEntity::new, MobCategory.MISC)
                    .sized(0.7F, 0.26F).clientTrackingRange(10).updateInterval(1)
                    .build(id("witch_broom").toString()));

    public BroomAddon(IEventBus modBus) {
        ITEMS.register(modBus);
        PARTICLES.register(modBus);
        IcePath.BLOCKS.register(modBus);
        ENTITIES.register(modBus);
        CREATIVE_TABS.register(modBus);
        modBus.addListener(BroomInput::register);
        NeoForge.EVENT_BUS.addListener(BroomCombat::protect);
        NeoForge.EVENT_BUS.addListener(BroomAddon::extinguishRider);
        NeoForge.EVENT_BUS.addListener(BroomCombat::incoming);
        NeoForge.EVENT_BUS.addListener(BroomCombat::retaliate);
        NeoForge.EVENT_BUS.addListener(WispEscort::changeTarget);
        NeoForge.EVENT_BUS.addListener(WispEscort::clearTarget);
    }

    private static void extinguishRider(PlayerTickEvent.Post event) {
        // ServerPlayer.doTick can ignite the rider in lava after the vehicle's tick.
        Player player = event.getEntity();
        if (player.getVehicle() instanceof BroomEntity broom && broom.variant() == BroomVariant.ICE) {
            player.setTicksFrozen(0);
        }
        if (BroomEntity.protects(player)) {
            BroomEntity.clearRiderFire(player);
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}

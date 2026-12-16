package local.broomaddon;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(BroomAddon.MOD_ID)
public final class BroomAddon {
    public static final String MOD_ID = "broom_addon";

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);

    public static final DeferredItem<Item> ENCHANTED_WHEAT = ITEMS.registerSimpleItem("enchanted_wheat");
    public static final DeferredItem<Item> MAGIC_STICK = ITEMS.registerSimpleItem("magic_stick");
    public static final DeferredItem<BroomItem> BROOM = ITEMS.registerItem("witch_broom", BroomItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredHolder<EntityType<?>, EntityType<BroomEntity>> BROOM_ENTITY = ENTITIES.register("witch_broom",
            () -> EntityType.Builder.<BroomEntity>of(BroomEntity::new, MobCategory.MISC)
                    .sized(0.7F, 0.26F).clientTrackingRange(10).updateInterval(1)
                    .build(id("witch_broom").toString()));

    public BroomAddon(IEventBus modBus) {
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        modBus.addListener(this::populateTabs);
        modBus.addListener(BroomInput::register);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private void populateTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(ENCHANTED_WHEAT);
            event.accept(MAGIC_STICK);
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BROOM);
        }
    }
}

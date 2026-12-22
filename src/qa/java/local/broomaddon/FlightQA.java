package local.broomaddon;

import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.damage.ISSDamageTypes;
import io.redspace.ironsspellbooks.damage.SpellDamageSource;
import io.redspace.ironsspellbooks.registries.EntityRegistry;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

// Only compiled in the separate QA profile. Never open a user's save.
@EventBusSubscriber(modid = BroomAddon.MOD_ID, value = Dist.CLIENT)
public class FlightQA {
    private static final String WORLD = "FlightQA" + System.currentTimeMillis();
    private static final double[][] EXPECTED = {
        {100,100,100,100}, {135,115,110,120}, {115,125,150,120}, {120,130,135,115},
        {110,135,125,130}, {130,155,115,105}, {120,115,120,150}, {125,125,125,125}
    };
    private static final BroomVariant[] TYPES = BroomVariant.values();
    private static ServerLevel level;
    private static ServerPlayer p;
    private static BroomEntity mount;
    private static BlockPos base, water;
    private static long frozen;
    private static int ticks, serverTicks, frame, index, waitUntil;
    private static volatile int phase;
    private static final int[] particleLight = new int[3];
    private static boolean started, closed;

    static void log(String s) { System.out.println("EIGHT " + s); }
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    static void near(double got, double expected, String label) {
        check(Math.abs(got-expected) < .0001, label + " got " + got + " expected " + expected);
    }
    static ItemStack item(BroomVariant v) {
        return new ItemStack(BuiltInRegistries.ITEM.get(BroomAddon.id(v.id)));
    }
    static BroomEntity make(BroomVariant v) {
        var b = new BroomEntity(BroomAddon.BROOM_ENTITY.get(), level);
        b.setStoredItem(item(v));
        b.moveTo(Vec3.atCenterOf(base.above(7)), 0, 0);
        return b;
    }
    static BroomEntity ride(BroomVariant v) {
        p.stopRiding();
        var b = make(v);
        check(p.startRiding(b, true), "mount " + v);
        b.positionRider(p);
        return b;
    }
    static void input(BroomEntity b, int flags, int n) {
        b.updateInput(new BroomInput((byte) flags));
        for (int i=0; i<n; i++) b.tick();
    }
    static <T extends Mob> T mob(EntityType<T> type, BroomEntity b, double x, double z) {
        T m = type.create(level);
        m.setNoAi(true);
        m.setPos(b.position().add(x,0,z));
        level.addFreshEntity(m);
        return m;
    }

    static void common(BroomVariant v) {
        var recipe = level.getRecipeManager().byKey(BroomAddon.id(v.id)).orElseThrow();
        var r = (ShapedRecipe) recipe.value();
        for (boolean mirror : List.of(false,true)) {
            var slots = new ArrayList<ItemStack>();
            for (int i=0; i<9; i++) slots.add(ItemStack.EMPTY);
            for (int i=0; i<r.getIngredients().size(); i++) {
                int x = i % r.getWidth(), y = i / r.getWidth();
                var ingredient = r.getIngredients().get(i);
                if (!ingredient.isEmpty()) slots.set((mirror ? 2-x : x) + 3*y, ingredient.getItems()[0].copy());
            }
            var grid = CraftingInput.of(3,3,slots);
            var match = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
            check(match.id().equals(recipe.id()), "recipe " + v);
            var out = r.assemble(grid, level.registryAccess());
            check(out.is(item(v).getItem()) && out.getCount()==1 && out.getMaxStackSize()==1,"output " + v);
            for (int i=0; i<9; i++) p.getInventory().setItem(i, slots.get(i));
            p.inventoryMenu.broadcastChanges();
            check(p.getRecipeBook().contains(recipe), "book " + v);
            p.getInventory().clearContent();
            slots.set(slots.indexOf(slots.stream().filter(s -> !s.isEmpty()).findFirst().orElseThrow()),ItemStack.EMPTY);
            check(!r.matches(CraftingInput.of(3,3,slots),level), "missing ingredient " + v);
        }
        var stack = item(v);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("QA"));
        p.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(base), Direction.UP, base, false);
        check(stack.useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,hit)).consumesAction() && stack.isEmpty(), "place " + v);
        var b = level.getEntitiesOfClass(BroomEntity.class,new AABB(base).inflate(2)).getFirst();
        var save = b.saveWithoutId(new CompoundTag());
        var copy = make(BroomVariant.FIRE);
        copy.load(save);
        check(copy.variant()==v && copy.getPickResult().getHoverName().getString().equals("QA"), "save " + v);
        save.remove("BroomItem");
        copy.load(save);
        check(copy.variant()==BroomVariant.MAGIC, "legacy");
        level.setBlock(base.above(2),Blocks.STONE.defaultBlockState(),2);
        b.interact(p,InteractionHand.MAIN_HAND);
        check(!p.isPassenger(), "low ceiling");
        level.setBlock(base.above(2),Blocks.AIR.defaultBlockState(),2);
        b.interact(p,InteractionHand.MAIN_HAND);
        check(p.getVehicle()==b && b.getY()>base.getY()+1, "ground mount " + v);
        p.stopRiding();
        p.setShiftKeyDown(true);
        b.interact(p,InteractionHand.MAIN_HAND);
        p.setShiftKeyDown(false);
        check(b.isRemoved() && p.getInventory().getItem(0).getHoverName().getString().equals("QA"), "pickup " + v);
        p.getInventory().clearContent();
        b = ride(v);
        var origin = b.position();
        var values = EXPECTED[v.ordinal()];
        input(b,5,1);
        near(b.getZ()-origin.z, .0209*values[1]/100, "accel " + v);
        near(b.getY()-origin.y, .272*values[3]/100, "ascent " + v);
        input(b,8,1);
        near(b.getY(),origin.y,"descent " + v);
        input(b,1,42);
        double z = b.getZ();
        input(b,1,1);
        near(b.getZ()-z,.61732*values[0]/100,"max " + v);
        input(b,16,1);
        near(b.getYRot(),-5.75*values[2]/100,"turn " + v);
        input(b,2,60);
        check(b.getZ()<z,"reverse " + v);
        p.stopRiding();
        for (var liquid : List.of(Blocks.WATER,Blocks.LAVA)) {
            b = ride(v);
            var pos = b.blockPosition();
            level.setBlock(pos,liquid.defaultBlockState(),2);
            b.tick();
            boolean immune = v==BroomVariant.FIRE && liquid==Blocks.LAVA;
            check(p.isPassenger()==immune, "liquid " + v + liquid);
            p.stopRiding();
            level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        }
        for (boolean drops : List.of(true,false)) {
            level.getGameRules().getRule(GameRules.RULE_DOENTITYDROPS).set(drops,level.getServer());
            var target = make(v);
            level.addFreshEntity(target);
            p.startRiding(target,true);
            target.hurt(level.damageSources().playerAttack(p),1);
            var items = level.getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(9));
            check(!p.isPassenger() && target.isRemoved() && items.stream().anyMatch(i -> i.getItem().is(item(v).getItem()))==drops,"drops " + v);
            items.forEach(Entity::discard);
        }
        log("PASS recipe + book, place, mount, pickup, save, flight, liquids, drops " + v);
    }

    static void health(DamageSource source, float damage, float expected) {
        p.setHealth(20);
        p.invulnerableTime = 0;
        if (source instanceof SpellDamageSource) {
            io.redspace.ironsspellbooks.damage.DamageSources.applyDamage(p,damage,source);
        } else {
            p.hurt(source,damage);
        }
        near(20-p.getHealth(),expected,"damage " + source);
    }
    static void elementalProtection() {
        var b = ride(BroomVariant.FIRE);
        Mob pyro = mob(EntityRegistry.PYROMANCER.get(),b,0,5);
        Mob cryo = mob(EntityRegistry.CRYOMANCER.get(),b,0,-5);
        var bolt = SpellRegistry.FIREBOLT_SPELL.get().getDamageSource(pyro);
        var icicle = SpellRegistry.ICICLE_SPELL.get().getDamageSource(cryo);
        var field = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ISSDamageTypes.FIRE_FIELD), pyro);
        health(bolt,10,2);
        health(SpellRegistry.FIRE_BREATH_SPELL.get().getDamageSource(pyro),5,1);
        health(SpellRegistry.MAGMA_BOMB_SPELL.get().getDamageSource(pyro),10,2);
        health(field,3,.6F);
        health(icicle,10,10);
        health(level.damageSources().inFire(),4,0);
        health(level.damageSources().onFire(),4,0);
        health(level.damageSources().lava(),4,0);
        p.igniteForSeconds(5);
        b.positionRider(p);
        check(!p.isOnFire(),"extinguish");
        p.stopRiding();
        health(bolt,10,10);
        health(field,3,3);
        health(level.damageSources().inFire(),4,4);
        health(level.damageSources().lava(),4,4);

        ride(BroomVariant.ICE);
        health(icicle,10,2);
        health(SpellRegistry.CONE_OF_COLD_SPELL.get().getDamageSource(cryo),3,.6F);
        health(level.damageSources().freeze(),3,0);
        health(bolt,10,10);
        p.stopRiding();
        health(icicle,10,10);
        health(level.damageSources().freeze(),3,3);
        pyro.discard();
        cryo.discard();
        log("PASS fire and ice spells 20%, field, environmental immunity, opposite school and dismount");
    }

    static void abilities() {
        elementalProtection();
        var b = ride(BroomVariant.NATURE);
        p.getFoodData().setFoodLevel(17);
        p.getFoodData().setSaturation(0);
        input(b,0,299);
        near(p.getFoodData().getFoodLevel(),17,"hunger delay");
        input(b,0,1);
        near(p.getFoodData().getFoodLevel(),18,"feed");
        near(p.getFoodData().getSaturationLevel(),0,"saturation");
        BlockPos at = b.blockPosition();
        level.setBlock(at.south(),Blocks.OAK_LEAVES.defaultBlockState(),2);
        level.setBlock(at.south(3),Blocks.OAK_LOG.defaultBlockState(),2);
        input(b,1,22);
        near(b.getZ(),at.getZ()+2.65,"leaves until log");
        level.setBlock(at.south(),Blocks.AIR.defaultBlockState(),2);
        level.setBlock(at.south(3),Blocks.AIR.defaultBlockState(),2);
        log("PASS fire and nature");
        b = ride(BroomVariant.BLOOD);
        var cow = mob(EntityType.COW,b,0,.4);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        cow.setHealth(80);
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.GLASS_BOTTLE));
        input(b,4,1);
        input(b,8,1);
        input(b,0,3);
        near(cow.getHealth(),80,"stationary/vertical");
        input(b,1,1);
        near(cow.getHealth(),80-4-8*Math.pow(b.variant().acceleration/b.variant().maxSpeed,2),"slow sweep");
        check(p.getOffhandItem().is(BuiltInRegistries.ITEM.get(ResourceLocation.parse("irons_spellbooks:blood_vial"))), "offhand blood");
        float hp = cow.getHealth();
        cow.invulnerableTime = 0;
        input(b,1,38);
        near(cow.getHealth(),hp,"one contact");
        cow.setPos(b.position().add(0,0,.85));
        input(b,1,1);
        near(cow.getHealth(),hp-12,"max sweep");
        cow.discard();
        log("PASS blood");
        b = ride(BroomVariant.HOLY);
        var skeleton = mob(EntityType.SKELETON,b,0,4);
        var spider = mob(EntityType.SPIDER,b,2,4);
        health(level.damageSources().mobAttack(skeleton),8,6);
        health(level.damageSources().mobAttack(spider),8,7.2F);
        p.setHealth(12);
        input(b,0,199);
        near(p.getHealth(),12,"no early heal");
        input(b,0,1);
        near(p.getHealth(),13,"heal");
        log("PASS holy");
        b = ride(BroomVariant.LIGHTNING);
        health(level.damageSources().lightningBolt(),5,0);
        var arrow = EntityType.ARROW.create(level);
        arrow.setOwner(skeleton);
        health(level.damageSources().arrow(arrow,skeleton),3,3);
        near(skeleton.getHealth(),16,"retaliate at archer");
        health(level.damageSources().mobAttack(skeleton),3,3);
        near(skeleton.getHealth(),16,"cooldown");
        p.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(4);
        p.setAbsorptionAmount(4);
        health(level.damageSources().mobAttack(spider),3,0);
        near(spider.getHealth(),12,"absorption, second target");
        p.setAbsorptionAmount(0);
        skeleton.setPos(b.position().add(0,0,34));
        skeleton.invulnerableTime = 0;
        health(level.damageSources().mobAttack(skeleton),3,3);
        near(skeleton.getHealth(),16,"range");
        skeleton.discard();
        spider.discard();
        level.setRainLevel(1);
        level.setThunderLevel(1);
        var inv = p.getInventory();
        inv.clearContent();
        inv.setItem(0,new ItemStack(Items.GLASS_BOTTLE,2));
        input(b,0,1199);
        near(inv.getItem(0).getCount(),2,"storm delay");
        input(b,0,1);
        near(inv.getItem(0).getCount(),1,"storm cost");
        check(inv.getItem(1).is(BuiltInRegistries.ITEM.get(ResourceLocation.parse("irons_spellbooks:lightning_bottle"))),"bottled lightning");
        for (int i=0; i<36; i++) inv.setItem(i,new ItemStack(Items.STONE,64));
        inv.setItem(0,new ItemStack(Items.GLASS_BOTTLE,2));
        input(b,0,1200);
        near(inv.getItem(0).getCount(),2,"full inventory");
        inv.clearContent();
        level.setRainLevel(0);
        level.setThunderLevel(0);
        log("PASS lightning");
        b = ride(BroomVariant.EVOCATION);
        var raider = mob(EntityType.PILLAGER,b,2,2);
        raider.setTarget(p);
        check(raider.getTarget()==null,"neutrality");
        var first = mob(EntityType.CREEPER,b,4,0);
        var second = mob(EntityType.CREEPER,b,-5,0);
        Vec3 original = first.position();
        Vec3 parked = b.position();
        input(b,0,19);
        near(first.getHealth(),19,"first wisp at rest");
        near(first.position().subtract(original).horizontalDistance(),3,"knockback");
        near(second.getHealth(),20,"no early shot");
        input(b,0,11);
        near(second.getHealth(),19,"second wisp at rest");
        near(b.distanceToSqr(parked),0,"escort without movement");
        p.stopRiding();
        input(b,0,45);
        near(first.getHealth(),19,"no first wisp after dismount");
        near(second.getHealth(),19,"no second wisp after dismount");
        check(p.startRiding(b,true),"remount for wall test");
        first.discard();
        second.discard();
        var hidden = mob(EntityType.CREEPER,b,5,0);
        for (int dy=0;dy<4;dy++) level.setBlock(at.east(2).above(dy),Blocks.STONE.defaultBlockState(),2);
        for (int i=0;i<30;i++) input(b,i%2==0?4:8,1);
        near(hidden.getHealth(),20,"no shots through wall");
        hidden.discard();
        for (int dy=0;dy<4;dy++) level.setBlock(at.east(2).above(dy),Blocks.AIR.defaultBlockState(),2);
        raider.hurt(level.damageSources().playerAttack(p),1);
        p.stopRiding();
        p.startRiding(b,true);
        raider.setTarget(p);
        check(raider.getTarget()==p,"remount after aggression");
        near(p.getPersistentData().getLong("broom_addon:hostile_until")-level.getGameTime(),1200,"neutrality timer");
        p.getPersistentData().putLong("broom_addon:hostile_until",level.getGameTime());
        raider.setTarget(null);
        raider.setTarget(p);
        check(raider.getTarget()==null,"neutrality restored");
        p.stopRiding();
        raider.setTarget(p);
        check(raider.getTarget()==p,"unmounted");
        raider.discard();
        log("PASS wisps + neutrality");
        b = ride(BroomVariant.ICE);
        for (int i=0; i<42; i++) level.setBlock(at.below(3).south(i),Blocks.SNOW_BLOCK.defaultBlockState(),2);
        input(b,1,40);
        double z = b.getZ();
        input(b,1,1);
        near(b.getZ()-z,.61732*1.55,"boost");
        for (int i=0; i<42; i++) level.setBlock(at.below(3).south(i),Blocks.AIR.defaultBlockState(),2);
        b.setPos(Vec3.atCenterOf(at));
        input(b,1,39);
        z = b.getZ();
        input(b,1,1);
        near(b.getZ()-z,.61732*1.55,"boost grace");
        z = b.getZ();
        input(b,1,1);
        check(b.getZ()-z<.61732*1.55 && b.getZ()-z>.61732*1.10,"smooth cap");
        b = ride(BroomVariant.ICE);
        // Keep the thawing pool out of the flight lane, including the scythe's higher seat.
        water = at.below().east(20);
        b.setPos(Vec3.atCenterOf(water.above()));
        b.positionRider(p);
        level.setBlock(water.west(3),Blocks.STONE.defaultBlockState(),2);
        level.setBlock(water.east(3),Blocks.STONE.defaultBlockState(),2);
        for (int i=-2; i<=2; i++) {
            level.setBlock(water.offset(i,0,-1),Blocks.STONE.defaultBlockState(),2);
            level.setBlock(water.offset(i,0,1),Blocks.STONE.defaultBlockState(),2);
            level.setBlock(water.offset(i,-1,0),Blocks.STONE.defaultBlockState(),2);
            level.setBlock(water.offset(i,0,0),Blocks.WATER.defaultBlockState(),2);
        }
        input(b,8,3);
        check(p.isPassenger() && b.getY()>=water.getY()+1,"surface");
        for (int i=-2; i<=2; i++)
            check(level.getBlockState(water.offset(i,0,0)).is(IcePath.PATH.get())==(Math.abs(i)<=1),"width");
        frozen = level.getGameTime();
        p.stopRiding();
        log("PASS ice");
    }

    static void models(Minecraft mc) {
        var holy = BroomAnimation.get(BroomVariant.HOLY);
        near(holy.frameAt(20), 32.5, "holy frames per second");
        near(holy.frameAt(20.5), 33.3125, "holy partial tick");
        near(holy.frameAt(62), 0.75, "holy 100 frame loop");
        near(BroomAnimation.get(BroomVariant.ICE).frameAt(20), 24, "BRM1 timing");
        log("PASS holy 32.5 fps, interpolation and loop, BRM1 timing");
        var mgr = mc.getModelManager();
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(),true,mc.level.registryAccess());
        var tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(BroomAddon.id("main"));
        for (var v : TYPES) {
            var model = mgr.getModel(BroomClient.model(v));
            check(model!=mgr.getMissingModel() && !model.getQuads(null,null,RandomSource.create()).isEmpty(),"model " + v);
            var stack = item(v);
            check(mc.getItemRenderer().getModel(stack,mc.level,null,0)!=mgr.getMissingModel(),"icon " + v);
            check(tab.contains(stack) && CreativeModeTabs.searchTab().contains(stack),"creative " + v);
            var tips = stack.getTooltipLines(Item.TooltipContext.of(mc.level),mc.player,TooltipFlag.Default.NORMAL);
            check(tips.size()>=6 && tips.stream().noneMatch(t->t.getString().contains("broom_addon.")),"translation " + v);
            log("PASS " + tips.stream().map(Component::getString).toList());
        }
    }

    static void shot(Minecraft mc, String name) throws Exception {
        try (var img = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            img.writeToFile(new File(name+".png"));
        }
    }

    static int brightest(Level world, BlockPos center) {
        int max = 0;
        for (var pos : BlockPos.betweenClosed(center.offset(-4,-3,-4),center.offset(4,3,4))) {
            max = Math.max(max, world.getBrightness(LightLayer.BLOCK,pos));
        }
        return max;
    }

    @SubscribeEvent public static void client(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (closed) return;
        try {
            if (++ticks % 300==0) log("screen " + mc.screen + " phase " + phase + " frame " + frame);
            if (phase==99 || ticks>4800) {
                closed=true;
                if (mc.level!=null) { mc.level.disconnect(); mc.disconnect(); }
                mc.stop();
                return;
            }
            if (!started && mc.screen instanceof TitleScreen && mc.getOverlay()==null) {
                started=true;
                mc.options.hideGui=true;
                mc.options.fov().set(62);
                mc.options.pauseOnLostFocus = false;
                var rules = new GameRules();
                rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false,null);
                rules.getRule(GameRules.RULE_DAYLIGHT).set(false,null);
                rules.getRule(GameRules.RULE_FALL_DAMAGE).set(false,null);
                var settings = new LevelSettings(WORLD,GameType.SURVIVAL,false,Difficulty.NORMAL,true,rules,WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel(WORLD,settings,new WorldOptions(239L,false,false), a ->
                    a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),mc.screen);
                return;
            }
            if (phase==8 && mc.screen instanceof BackupConfirmScreen screen) {
                for (var w:screen.children()) if (w instanceof net.minecraft.client.gui.components.Button button &&
                        button.getMessage().getString().equals(Component.translatable("selectWorld.backupJoinSkipButton").getString())) {
                    button.onPress();
                    return;
                }
            }
            if (mc.level==null || mc.player==null || mc.screen!=null || mc.getOverlay()!=null) return;
            if (phase==1 && ++frame>=20) {
                models(mc);
                phase=2;
                mc.reloadResourcePacks().thenRun(() -> {
                    try { models(mc); log("PASS resource reload"); frame=0; phase=10; }
                    catch (Throwable t) { t.printStackTrace(); phase=99; }
                });
            } else if (phase==11 || phase==13 || phase==15) {
                mc.options.fov().set(phase==11 ? 36 : 32);
                frame++;
                if (phase==15 && frame==20) {
                    int i=0;
                    for (var type : List.of(BroomAddon.EMBER, BroomAddon.WISP_SHOT, BroomAddon.DISCHARGE)) {
                        var pos = Vec3.atCenterOf(base.offset(-12+12*i++,6,0));
                        mc.particleEngine.createParticle(type.get(), pos.x, pos.y, pos.z, 0, 0, 0);
                    }
                }
                // Electric sparks live just 2-3 ticks. Measure the peak across their whole flash.
                if (phase==15 && frame>20 && frame<=28) {
                    for (int i=0;i<3;i++) {
                        int value = brightest(mc.level,base.offset(-12+12*i,6,0));
                        particleLight[i]=Math.max(particleLight[i],value);
                    }
                    if (frame==28) {
                        String values = java.util.Arrays.toString(particleLight);
                        check(java.util.Arrays.equals(particleLight,new int[]{6,8,11}),"detached lights " + values);
                        log("PASS detached lights " + values);
                    }
                }
                if (frame==(phase==15 ? 95 : 65)) {
                    if (phase!=15) check(mc.crosshairPickEntity instanceof BroomHitbox, "outline hit " + phase);
                    shot(mc,"detail"+phase);
                    int light = brightest(mc.level,base.above());
                    log("detail " + phase + " block light " + light);
                    near(light,phase==11 ? 9 : phase==13 ? 14 : 0,"rest/cleanup light");
                    if (phase==13) check(mc.level.getBrightness(LightLayer.BLOCK,base.above())>0,"lantern spread");
                    frame=0;
                    if (phase==15) mc.options.fov().set(62);
                    phase++;
                }
            } else if (phase==4 && mc.player.getVehicle() instanceof BroomEntity b && b.variant()==TYPES[index]) {
                frame++;
                if (frame==5) {
                    near(b.flightEffectStrength(1),0,"rest effect");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    if (index==7) check(b.escortStrength(1)>0,"summon on mount");
                }
                if (frame==(index==7 ? 14 : 5)) {
                    if (index==7) {
                        near(b.flightEffectStrength(1),0,"no wake at rest");
                        near(b.escortStrength(1),1,"mounted escort");
                        near(brightest(mc.level,b.blockPosition()),10,"mounted wisp light");
                    }
                    shot(mc,"rest"+index);
                    mc.options.keyUp.setDown(true);
                }
                if (index==7 && frame>=14) near(b.escortStrength(1),1,"continuous escort");
                if (frame==27 || frame==44 || frame==86 || frame==131) {
                    near(b.flightEffectStrength(1),index==0?0:1,"flight " + b.variant());
                    int light = brightest(mc.level,b.blockPosition());
                    log("light " + b.variant() + " " + light);
                    check(index==0 ? light==0 : light>0,"moving light " + b.variant());
                    shot(mc,"flight"+index+"-"+frame);
                }
                if (index==7 && frame>=54 && frame<=104 && frame%5==0) shot(mc,"water"+frame);
                if (frame==50) mc.options.keyLeft.setDown(true);
                if (frame==170) {
                    mc.options.keyUp.setDown(false);
                    mc.options.keyLeft.setDown(false);
                }
                if (frame==(index==7 ? 265 : 183)) {
                    if (index==7) {
                        near(b.flightEffectStrength(1),0,"coast finished");
                        near(brightest(mc.level,b.blockPosition()),10,"stopped wisp light");
                        shot(mc,"escort-stopped");
                    }
                    mc.options.keyShift.setDown(true);
                    log("PASS movement " + b.variant());
                    frame=0;
                    phase=5;
                }
            } else if (phase==5 && !mc.player.isPassenger()) {
                mc.options.keyShift.setDown(false);
                if (index==7) {
                    if (++frame<14) return;
                    var b=(BroomEntity)mc.level.getEntity(mount.getId());
                    check(b!=null && !b.isVehicle(),"empty broom");
                    near(b.escortStrength(1),0,"return on dismount");
                    near(brightest(mc.level,b.blockPosition()),9,"only cage light remains");
                    log("PASS mounted escort, stop, dismount and lights");
                }
                frame=0;
                phase=6;
            } else if (phase==7 && ++frame>30) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.fov().set(36);
                shot(mc,"all");
                phase=8;
                mc.level.disconnect();
                mc.disconnect();
                frame=0;
                mc.createWorldOpenFlows().openWorld(WORLD,()->{ log("open failed"); phase=99; });
            } else if (phase==8 && ++frame>=35) {
                var list = mc.level.getEntitiesOfClass(BroomEntity.class,mc.player.getBoundingBox().inflate(18));
                check(list.stream().map(BroomEntity::variant).distinct().count()==8,"save and reopen");
                for (var b:list) check(b.getPickResult().is(item(b.variant()).getItem()),"saved item");
                shot(mc,"reopen");
                log("SUCCESS save and reopen eight");
                phase=99;
            }
        } catch (Throwable t) { t.printStackTrace(); phase=99; }
    }

    @SubscribeEvent public static void server(ServerTickEvent.Post event) {
        if (!started || phase==8 || phase==99 || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        try {
            p = event.getServer().getPlayerList().getPlayers().getFirst();
            level = p.serverLevel();
            if (++serverTicks < 95) return;
            if (phase==0) {
                base = new BlockPos(p.getBlockX(),103,p.getBlockZ()+5);
                for (int i=-14;i<=14;i++) for (int k=-12;k<=48;k++)
                    level.setBlock(base.offset(i,0,k),Blocks.GRASS_BLOCK.defaultBlockState(),2);
                p.connection.teleport(base.getX()+.5,104,base.getZ()-4,0,0);
                for (var v:TYPES) common(v);
                abilities();
                p.setHealth(20);
                p.setDeltaMovement(Vec3.ZERO);
                p.connection.teleport(base.getX()+.5,104,base.getZ()-4,0,0);
                phase=1;
            }
            if (water!=null && level.getGameTime()-frozen==399) check(level.getBlockState(water).is(IcePath.PATH.get()),"early thaw");
            if (water!=null && level.getGameTime()-frozen==400) {
                check(level.getBlockState(water).is(Blocks.WATER),"thaw");
                log("PASS water 400");
            }
            if (phase==10 || phase==12) {
                boolean book = phase==10;
                if (!book) {
                    mount.discard();
                    level.setDayTime(18000);
                }
                mount=make(book ? BroomVariant.EVOCATION : BroomVariant.ICE);
                mount.moveTo(base.getX()+.5-(book?.70:.4),book?104.06:104.34,base.getZ()+.5-(book?.49:.29),125,0);
                level.addFreshEntity(mount);
                p.connection.teleport(base.getX()+.5,104,base.getZ()-(book?1:1.5),0,book?35:25);
                phase++;
            } else if (phase==14) {
                near(brightest(level,base.above()),0,"no server light");
                mount.discard();
                phase=15;
            } else if (phase==16) {
                phase=3;
            }
            if (phase==4) check(mount.isVehicle(),"unexpected dismount " + mount.variant() + " at " + mount.position());
            if (phase==6) {
                check(mount.getYRot()<-90,"packet " + mount.variant());
                mount.discard();
                index++;
                // Allow release of the sneak key to reach the server before the next mount.
                waitUntil=serverTicks+15;
                phase=2;
            }
            if (waitUntil>0 && serverTicks>=waitUntil && !p.isShiftKeyDown()) {
                waitUntil=0;
                phase=3;
            }
            if (phase==3 && index<8) {
                if (index==7) {
                    level.setDayTime(1000);
                    for (int i=-11;i<20;i++) for (int z=9;z<46;z++)
                        level.setBlock(base.offset(i,0,z),Blocks.WATER.defaultBlockState(),2);
                }
                mount=make(TYPES[index]);
                mount.setPos(Vec3.atCenterOf(base.above(4)));
                level.addFreshEntity(mount);
                p.connection.teleport(mount.getX(),mount.getY(),mount.getZ(),65,index==7?26:17);
                check(p.startRiding(mount,true),"live mount");
                mount.positionRider(p);
                frame=0;
                phase=4;
            } else if (phase==3) {
                for (int i=0;i<8;i++) {
                    var b=make(TYPES[i]);
                    b.moveTo(base.getX()-5.0+3.4*(i%4),104.5+1.6*(i/4),base.getZ()+1,-72,0);
                    level.addFreshEntity(b);
                }
                p.connection.teleport(base.getX(),104,base.getZ()-11,0,0);
                frame=0;
                phase=7;
            }
        } catch (Throwable t) { t.printStackTrace(); phase=99; }
    }
}

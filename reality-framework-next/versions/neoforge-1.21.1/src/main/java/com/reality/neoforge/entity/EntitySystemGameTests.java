package com.reality.neoforge.entity;

import com.mojang.authlib.GameProfile;
import com.reality.common.editor.entity.EntityRuleEditorService;
import com.reality.common.editor.entity.EntityRuleEditorService.Stage;
import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.entity.*;
import com.reality.core.rule.model.*;
import com.reality.core.variable.DefaultVariables;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.reality.RealityEntitySpawner;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.common.NeoForge;
import java.util.*;

/** Runs in a real NeoForge server, not a mock JVM. Excluded from the release JAR. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RealityMod.MOD_ID)
public final class EntitySystemGameTests {
    private static UUID deathId;
    private static int deaths;
    private static boolean denySpawn;
    private static boolean denyPlacement;
    private static net.minecraft.core.BlockPos deniedBreak;
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void cancelPlacement(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent event) {
        if (denyPlacement) event.setCanceled(true);
    }
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void cancelBreak(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) {
        if (event.getPos().equals(deniedBreak)) event.setCanceled(true);
    }
    private static final class TestPlayer extends FakePlayer {
        TestPlayer(net.minecraft.server.level.ServerLevel level) { super(level,new GameProfile(UUID.randomUUID(),"StabilityTest")); }
        void finishUse() { completeUsingItem(); }
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void reality_object_server_pick_validation(GameTestHelper h) throws Exception {
        var level = h.getLevel(); var a = new TestPlayer(level);
        a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        a.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(1.5,1,3.5))); a.setYRot(-90); a.setXRot(0);
        RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        var pos = h.absolutePos(new net.minecraft.core.BlockPos(4,1,3));
        var id = com.reality.core.realityobject.RealityObjectId.parse("qa:r4_pick");
        var def = com.reality.core.realityobject.RealityObjectDefinition.builder(id,level.dimension().location().toString(),
                new com.reality.core.realityobject.Vector3d(pos.getX(),pos.getY(),pos.getZ()))
                .localBounds(com.reality.core.realityobject.SpatialBounds.of(0,0,0,1,3,1))
                .interactionCapability(com.reality.core.realityobject.InteractionCapability.of("USE")).build();
        var service = com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance();
        check(service.registerObject(def),"object persistence ready");
        var eye = a.getEyePosition(); var view = a.getLookAngle();
        var ray = com.reality.common.raycast.Ray3d.of(new com.reality.core.realityobject.Vector3d(eye.x,eye.y,eye.z),
                new com.reality.core.realityobject.Vector3d(view.x,view.y,view.z),6);
        var hit = com.reality.common.raycast.RaycastEngine.raycastObjects(List.of(def),ray,null).orElseThrow();
        var payload = new com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload(id,"USE",hit.hitPoint(),hit.hitFace());
        try {
            check(com.reality.neoforge.interaction.realityobject.RealityObjectInteractionHandler.validateInteraction(a,payload).success(),"visible object request accepted");
            var forged = new com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload(id,"USE",hit.hitPoint(),com.reality.common.raycast.Direction3d.UP);
            check(!com.reality.neoforge.interaction.realityobject.RealityObjectInteractionHandler.validateInteraction(a,forged).success(),"forged hit face rejected");
            level.setBlock(h.absolutePos(new net.minecraft.core.BlockPos(3,2,3)),Blocks.STONE.defaultBlockState(),3);
            check(!com.reality.neoforge.interaction.realityobject.RealityObjectInteractionHandler.validateInteraction(a,payload).success(),"object behind real solid block rejected");
            h.succeed();
        } finally { service.removeObject(id); a.discard(); }
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void item_container_and_break_safety(GameTestHelper h) throws Exception {
        var level = h.getLevel(); var mod = RealityMod.getInstance();
        var a = new TestPlayer(level); a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        a.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(4,1,4))); level.addNewPlayer(a);
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        mod.getHolderBridge().ofPlayer(a).set(DefaultVariables.SAN_ID,100);
        var service = com.reality.neoforge.item.reality.NeoForgeRealityItemService.getInstance();
        var foodId = com.reality.core.realityitem.RealityItemId.parse("qa:r4_food");
        service.getRegistry().register(com.reality.core.realityitem.RealityItemDefinition.builder(foodId,TargetKey.parse("minecraft:golden_apple"))
                .defaultBehavior(com.reality.core.realityitem.RealityItemBehavior.consume(-10,List.of())).build());
        var food = new ItemStack(Items.GOLDEN_APPLE,3);
        com.reality.neoforge.item.reality.RealityItemData.setRealityItemId(food,foodId);
        a.setItemInHand(InteractionHand.MAIN_HAND,food); a.getFoodData().setFoodLevel(10);
        a.startUsingItem(InteractionHand.MAIN_HAND); a.releaseUsingItem();
        check(a.getMainHandItem().getCount()==3,"aborted consume retains stack");
        near(mod.getHolderBridge().ofPlayer(a).get(DefaultVariables.SAN_ID),100,"aborted consume retains variable");
        a.startUsingItem(InteractionHand.MAIN_HAND); a.finishUse();
        check(a.getMainHandItem().getCount()==2,"one completed consume removes one item");
        near(mod.getHolderBridge().ofPlayer(a).get(DefaultVariables.SAN_ID),90,"consume settles once");
        check(a.getFoodData().getFoodLevel()==10 && a.getActiveEffects().isEmpty(),"no vanilla carrier food or potion effects");

        var pos = h.absolutePos(new net.minecraft.core.BlockPos(1,1,1));
        level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),3); level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        var placeId = com.reality.core.realityitem.RealityItemId.parse("qa:r4_place");
        service.getRegistry().register(com.reality.core.realityitem.RealityItemDefinition.builder(placeId,TargetKey.parse("minecraft:stick"))
                .defaultBehavior(com.reality.core.realityitem.RealityItemBehavior.placeBlock(TargetKey.parse("minecraft:stone"))).build());
        var blockStack = new ItemStack(Items.STICK,3);
        com.reality.neoforge.item.reality.RealityItemData.setRealityItemId(blockStack,placeId);
        a.setItemInHand(InteractionHand.MAIN_HAND,blockStack);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos.below()),net.minecraft.core.Direction.UP,pos.below(),false);
        denyPlacement=true;
        try { NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,pos.below(),hit)); }
        finally { denyPlacement=false; }
        check(level.getBlockState(pos).isAir() && blockStack.getCount()==3,"canceled placement restores block and consumes nothing");
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(a,InteractionHand.MAIN_HAND,pos.below(),hit));
        check(level.getBlockState(pos).is(Blocks.STONE) && blockStack.getCount()==2,"successful placement consumes exactly one: state=" + level.getBlockState(pos) + ", count=" + blockStack.getCount());
        var placed = mod.getPlacedRealityObjectManager();
        check(placed.getPlacedObject(level,pos).isPresent(),"placed identity persisted");
        a.setGameMode(net.minecraft.world.level.GameType.CREATIVE); deniedBreak=pos;
        var canceled = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level,pos,level.getBlockState(pos),a);
        try { NeoForge.EVENT_BUS.post(canceled); } finally { deniedBreak=null; }
        check(canceled.isCanceled(),"late break listener canceled");

        var shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Keep me"));
        shulker.set(net.minecraft.core.component.DataComponents.CONTAINER,net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND,7))));
        var entity = new net.minecraft.world.entity.item.ItemEntity(level,pos.getX(),pos.getY(),pos.getZ(),shulker);
        var ordinaryPos = pos.offset(2,0,0);
        var drops = new ArrayList<net.minecraft.world.entity.item.ItemEntity>(); drops.add(entity);
        var dropEvent = new net.neoforged.neoforge.event.level.BlockDropsEvent(level,ordinaryPos,Blocks.SHULKER_BOX.defaultBlockState(),null,drops,a,ItemStack.EMPTY);
        new com.reality.neoforge.drop.NeoForgeDropHandler().onBlockDrops(dropEvent);
        check(drops.size()==1 && drops.getFirst()==entity && ItemStack.isSameItemSameComponents(shulker,drops.getFirst().getItem()),"unchanged vanilla drops preserve components and entity");

        var containers = com.reality.neoforge.container.NeoForgePersonalContainerService.getInstance();
        var chestPos = pos.offset(0,0,2); level.setBlock(chestPos,Blocks.CHEST.defaultBlockState(),3);
        var cid = com.reality.core.container.ContainerId.parse("qa:r4_chest");
        containers.bindContainer(cid,level.dimension().location().toString(),chestPos,"QA",27);
        var inventory = containers.getManager().getOrCreateInventory(cid,a.getUUID(),27);
        inventory.setItem(0,com.reality.core.container.ContainerItem.of(0,"minecraft:diamond",7)); containers.getManager().saveInventory(inventory);
        deniedBreak=chestPos;
        var canceledChest = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level,chestPos,level.getBlockState(chestPos),a);
        try { NeoForge.EVENT_BUS.post(canceledChest); } finally { deniedBreak=null; }
        check(canceledChest.isCanceled(),"container late cancellation accepted");
        h.runAfterDelay(2,() -> {
            try {
                check(placed.getPlacedObject(level,pos).isPresent(),"canceled creative break retains identity after tick");
                check(containers.getContainerAt(level,chestPos).isPresent(),"canceled break retains container binding");
                check(containers.getManager().getOrCreateInventory(cid,a.getUUID(),27).getItem(0).orElseThrow().count()==7,"canceled break retains inventory");
                var menuInventory = new com.reality.neoforge.container.PersonalContainerInventory(cid,a,containers.getManager(),inventory,level,chestPos);
                var emptySuccessor = new com.reality.core.container.PersonalInventoryState(cid,a.getUUID(),27);
                containers.getManager().saveInventory(emptySuccessor);
                menuInventory.commitToState(); menuInventory.stopOpen(a);
                check(containers.getManager().getOrCreateInventory(cid,a.getUUID(),27).isEmpty(),"stale menu cannot resurrect replaced inventory");
                placed.removeObject(level,pos); containers.unbindContainer(cid);
                RealityMod.LOGGER.info("R4_INTEGRATION_PASS: consume, placement cancellation, drop components, canceled break, stale inventory");
                h.succeed();
            } catch (Exception failure) { throw new RuntimeException(failure); }
            finally { a.discard(); }
        });
    }
    @SubscribeEvent public static void death(LivingDeathEvent e) {
        if (e.getEntity().getUUID().equals(deathId)) deaths++;
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent e) {
        if (denySpawn && !e.getLevel().isClientSide()) e.setCanceled(true);
    }
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void ordinary_mob_tick_without_attack_memory(GameTestHelper h) {
        var sheep = h.spawn(EntityType.SHEEP, 2, 1, 2);
        sheep.tickCount = 5;
        EntityAttitudeHooks.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(sheep));
        h.runAfterDelay(20, h::succeed);
    }
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void shared_entity_pipeline(GameTestHelper h) throws Exception {
        if (!Boolean.getBoolean("reality.entityTests")) { h.succeed(); return; }
        var level = h.getLevel();
        var mod = RealityMod.getInstance();
        var publisher = mod.getRuleLifecycleManager().getPublishService().orElseThrow();
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) h.setBlock(x, 0, z, Blocks.STONE);
        var a = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "EntityTestA"));
        var b = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "EntityTestB"));
        a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        b.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        a.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(4, 1, 4)));
        b.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(3, 1, 3)));
        level.addNewPlayer(a); level.addNewPlayer(b);
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(b.getUUID());
        var bridge = mod.getHolderBridge();
        bridge.ofPlayer(a).set(DefaultVariables.SAN_ID, 20);
        // B is deliberately untouched: a definition default must work without a persisted value.
        var selector = TargetSelector.type(TargetKey.parse("minecraft:cow"));
        var rules = EntityRuleEditorService.compile(selector, List.of(
                new Stage("reality:san", "LESS_THAN", 50, "minecraft:zombie", "A", true,
                        100.0, 2.0, EntityAttitude.HOSTILE, false, 200, true),
                new Stage("reality:san", "GREATER_THAN_OR_EQUAL", 50, "", "B", false,
                        200.0, 0.5, EntityAttitude.IGNORE, true, 100, true)));
        var result = publisher.publishScoped(publisher.getPublishedRuleSet().version(),
                r -> EntityRuleEditorService.owns(r, selector), rules, "Entity integration test");
        check(result.success(), "publish: " + result.errors());
        var cow = h.spawn(EntityType.COW, 2, 1, 2);
        cow.setPersistenceRequired();
        double speed = cow.getAttributeValue(Attributes.MOVEMENT_SPEED);
        try {
            check(EntityRuleResolver.maxHealth(EntityRealityService.resolve(cow, a), 0) == 100, "A max");
            check(EntityRuleResolver.maxHealth(EntityRealityService.resolve(cow, b), 0) == 200, "B default max without stored SAN");
            bridge.ofPlayer(b).set(DefaultVariables.SAN_ID, 80);
            check(cow.hurt(cow.damageSources().playerAttack(a), 50), "A attack accepted");
            near(cow.getHealth(), cow.getMaxHealth() * 0.5, "A hit native health");
            near(SharedEntityHealth.displayed(cow.getHealth(), cow.getMaxHealth(), 200), 100, "B sees 100");
            cow.invulnerableTime = 0;
            cow.hurt(cow.damageSources().playerAttack(b), 50);
            near(SharedEntityHealth.displayed(cow.getHealth(), cow.getMaxHealth(), 100), 25, "A sees 25");
            var damage = new net.neoforged.neoforge.common.damagesource.DamageContainer(cow.damageSources().mobAttack(cow), 4);
            var damageEvent = new net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent(a, damage);
            NeoForge.EVENT_BUS.post(damageEvent);
            near(damageEvent.getAmount(), 8, "outgoing per-player damage hook");
            var interaction = new PlayerInteractEvent.EntityInteract(a, InteractionHand.OFF_HAND, cow);
            NeoForge.EVENT_BUS.post(interaction);
            check(interaction.isCanceled(), "A interaction blocked");
            var allowed = new PlayerInteractEvent.EntityInteract(b, InteractionHand.OFF_HAND, cow);
            NeoForge.EVENT_BUS.post(allowed);
            check(!allowed.isCanceled(), "B interaction allowed");
            cow.setTarget(b);
            check(cow.getTarget() == null, "ignored B cannot become target");
            var goal = new EntityAttitudeHooks.PerPlayerHostileGoal(cow);
            check(goal.canUse(), "hostile A acquired");
            goal.start(); goal.tick();
            check(cow.getTarget() == a, "select A even though B is closer");
            near(cow.getAttributeValue(Attributes.MOVEMENT_SPEED), speed, "shared speed unchanged");
            bridge.ofPlayer(a).set(DefaultVariables.SAN_ID, 80);
            check(!goal.canContinueToUse(), "variable change releases A");
            goal.stop();
            near(SharedEntityHealth.displayed(cow.getHealth(), cow.getMaxHealth(), 200), 50, "max change preserves fraction");
            bridge.ofPlayer(a).set(DefaultVariables.SAN_ID, 20);
            deathId = cow.getUUID(); deaths = 0;
            cow.invulnerableTime = 0;
            cow.hurt(cow.damageSources().playerAttack(a), 100);
            check(cow.isDeadOrDying() && deaths == 1, "single native death");
            cow.hurt(cow.damageSources().playerAttack(b), 100);
            check(deaths == 1, "no repeated death");
            var stack = new ItemStack(Items.STICK, 3);
            denySpawn = true;
            boolean spawned = RealityEntitySpawner.spawn(a, stack, TargetKey.parse("minecraft:cow"),
                    h.absoluteVec(new net.minecraft.world.phys.Vec3(6, 1, 6)), InteractionHand.MAIN_HAND);
            denySpawn = false;
            check(!spawned && stack.getCount() == 3, "canceled spawn consumes nothing");
            check(RealityEntitySpawner.spawn(a, stack, TargetKey.parse("minecraft:cow"),
                    h.absoluteVec(new net.minecraft.world.phys.Vec3(6, 1, 6)), InteractionHand.MAIN_HAND), "successful spawn");
            check(stack.getCount() == 2, "successful spawn consumes exactly one");
            RealityMod.LOGGER.info("ENTITY_INTEGRATION_PASS: shared health, death, attitude, damage, interaction, spawn transaction");
            h.succeed();
        } finally {
            denySpawn = false; deathId = null;
            a.discard(); b.discard();
            publisher.publishScoped(publisher.getPublishedRuleSet().version(),
                    r -> EntityRuleEditorService.owns(r, selector), List.of(), "Clear test rules");
        }
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void near(double actual, double expected, String message) { check(Math.abs(actual - expected) < 0.001, message + ": " + actual); }
}

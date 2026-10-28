package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.entity.SharedEntityHealth;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalEntityContentGameTests {
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"entitycontent:san","domain":"player","initial":50},{"id":"entitycontent:charge","domain":"entity","initial":1}],"canvas":{"boards":[{"id":"entity-content","name":"外部生物接入测试","values":{"entitycontent:charge":1},"nodes":[
        {"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},
        {"id":"health","type":"function","ability":"health","parentId":"root","params":{"health":100}},
        {"id":"check","type":"check","mode":"all","priority":4,"conditions":[{"source":"actor","ref":"entitycontent:san","op":"<","value":20},{"source":"self","ref":"entitycontent:charge","op":">=","value":1}]},
        {"id":"changed","type":"object","kind":"entity","props":{"appearance":"minecraft:villager","entityProfession":"librarian","entityProfessionLevel":"diamond","entityBiome":"desert","visualScale":1.5,"entityGear_head":"gold"}},
        {"id":"health2","type":"function","ability":"health","parentId":"changed","params":{"health":200}},
        {"id":"attack","type":"function","ability":"attack","parentId":"changed","params":{"damage":7}},
        {"id":"loot","type":"function","ability":"loot","parentId":"changed","params":{"drop":"minecraft:diamond"}}],"edges":[
        {"from":"root","to":"health","port":"next","mount":true},{"from":"root","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"},{"from":"changed","to":"health2","port":"next","mount":true},{"from":"changed","to":"attack","port":"next","mount":true},{"from":"changed","to":"loot","port":"next","mount":true}]}]}}}}
        """).getAsJsonObject();}
    static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="external_entity_shared_body_marker",timeoutTicks=30)
    public static void zero_size_marker_has_finite_shared_eye_and_attachments(GameTestHelper h){
        var marker=new net.minecraft.world.entity.decoration.ArmorStand(EntityType.ARMOR_STAND,h.getLevel());
        try{
            marker.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());marker.setNoGravity(true);check(h.getLevel().addFreshEntity(marker),"marker target joined");
            var data=new CompoundTag();data.putBoolean("Marker",true);data.putBoolean("NoGravity",true);marker.readAdditionalSaveData(data);
            check(marker.isMarker()&&marker.getBbWidth()==0&&marker.getBbHeight()==0,"native marker begins with genuine zero-size dimensions");
            var velocity=new net.minecraft.world.phys.Vec3(.1,.2,.3);marker.setDeltaMovement(velocity);var id=marker.getUUID();var health=marker.getHealth();
            BlueprintEntityBody.apply(marker,new com.reality.core.creator.content.EntityBlueprint.SharedBody("custom",2,3));marker.refreshDimensions();
            check(marker.getBbWidth()==2&&marker.getBbHeight()==3&&Float.isFinite(marker.getEyeHeight()),"marker resizing never produces NaN eye height");
            for(var type:EntityAttachment.values()){var point=marker.getAttachments().getClamped(type,0,0);check(Double.isFinite(point.x)&&Double.isFinite(point.y)&&Double.isFinite(point.z),"all native marker attachments remain finite");}
            check(marker.getUUID().equals(id)&&marker.getHealth()==health&&marker.getDeltaMovement().equals(velocity),"marker size does not alter identity, health or velocity");
            BlueprintEntityBody.apply(marker,null);check(marker.isMarker()&&marker.getBbWidth()==0&&marker.getBbHeight()==0&&Float.isFinite(marker.getEyeHeight()),"inherit restores original zero-size marker rather than forcing a body");
            RealityMod.LOGGER.info("EXTERNAL_ENTITY_SHARED_BODY_MARKER_PASS zero-size native marker, finite eye and attachments, unchanged velocity, native restore");h.succeed();
        }finally{BlueprintEntityBody.apply(marker,null);marker.discard();}
    }
    @GameTest(template="empty",batch="external_entity_shared_body",timeoutTicks=60)
    public static void custom_shared_dimensions_survive_views_reload_and_hot_edits(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("entity-body-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var online=ExternalEditorGameTests.onlineForTest(server,a,b);var spawned=new ArrayList<Entity>();
        CreatorWorkbenchService.start(server,isolated);
        try{
            for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            var doc=document();var root=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(0).getAsJsonObject();
            root.add("sharedBody",JsonParser.parseString("{\"mode\":\"custom\",\"width\":2,\"height\":3}"));ExternalContentDelivery.give(a,doc,"entity-content");
            var definition=ExternalContentCompiler.compile(doc,"entity-content").entity();var pig=new Pig(EntityType.PIG,level);var nativeSize=pig.getDimensions(pig.getPose());double speed=pig.getAttributeValue(Attributes.MOVEMENT_SPEED);float health=pig.getHealth();var identity=pig.getUUID();
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,definition.id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);pig.setDeltaMovement(.1,.2,.3);var velocity=pig.getDeltaMovement();spawned.add(pig);check(level.addFreshEntity(pig),"physical mob joined");
            check(Math.abs(pig.getBoundingBox().getXsize()-2)<.0001&&Math.abs(pig.getBoundingBox().getYsize()-3)<.0001,"native Size event applies real shared collision on join");
            var bridge=mod.getHolderBridge();var san=VariableId.parse("entitycontent:san");bridge.ofPlayer(a).set(san,50);bridge.ofPlayer(b).set(san,10);
            var snapshot=pig.getPersistentData().copy();long evaluations=BlueprintEntityRuntime.evaluations();
            var preview=BlueprintEntityRuntime.preview(pig,a,Map.of(com.reality.core.rule.model.VariableReference.observer(san),10d));check(preview.selected().appearance().equals("minecraft:villager"),"peek reads override only");
            check(evaluations==BlueprintEntityRuntime.evaluations()&&snapshot.equals(pig.getPersistentData())&&bridge.ofPlayer(a).get(san)==50,"peek does not mutate selection cache, NBT, or observer value");
            for(int i=0;i<1000;i++)BlueprintEntityRuntime.view(pig,i%2==0?a:b);
            pig.refreshDimensions();check(pig.getBbWidth()==2&&pig.getBbHeight()==3&&pig.getUUID().equals(identity)&&pig.getHealth()==health&&pig.getAttributeValue(Attributes.MOVEMENT_SPEED)==speed&&pig.getDeltaMovement().equals(velocity),"observer forms and native dimension refresh leave shared identity, health and speed unchanged");
            var saved=new CompoundTag();check(pig.save(saved),"custom body entity saved");pig.discard();var loaded=EntityType.loadEntityRecursive(saved,level,e->e);check(loaded instanceof Pig&&level.addFreshEntity(loaded),"custom body entity reload");spawned.add(loaded);var restored=(Pig)loaded;
            check(restored.getBbWidth()==2&&restored.getBbHeight()==3&&restored.getUUID().equals(identity),"body restored from library and persistent blueprint identity");CreatorWorkbenchService.start(server,isolated);BlueprintEntityBody.sync(restored);check(restored.getBbWidth()==2,"library restart preserves body");
            root.add("sharedBody",JsonParser.parseString("{\"mode\":\"custom\",\"width\":1.2,\"height\":2.4}"));ExternalContentDelivery.give(a,doc,"entity-content");net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(restored));
            check(Math.abs(restored.getBbWidth()-1.2)<.0001&&Math.abs(restored.getBbHeight()-2.4)<.0001,"hot template edit updates existing entity on real tick handler");
            root.add("sharedBody",JsonParser.parseString("{\"mode\":\"custom\",\"width\":65,\"height\":2}"));try{ExternalContentDelivery.give(a,doc,"entity-content");throw new GameTestAssertException("oversize body should not publish");}catch(IllegalArgumentException expected){check(expected.getMessage().contains("未发布、未截断"),"budget rejection is explicit");}
            check(Math.abs(CreatorWorkbenchService.findEntity(server,definition.id()).orElseThrow().sharedBody().width()-1.2)<.0001,"rejected body preserves published definition");
            root.add("sharedBody",JsonParser.parseString("{\"mode\":\"inherit\"}"));ExternalContentDelivery.give(a,doc,"entity-content");net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(restored));
            check(restored.getBbWidth()==nativeSize.width()&&restored.getBbHeight()==nativeSize.height()&&restored.getAttributeValue(Attributes.MOVEMENT_SPEED)==speed,"inherit restores native body without speed changes");
            RealityMod.LOGGER.info("EXTERNAL_ENTITY_SHARED_BODY_PASS native size, pure alternate preview, viewer independence, NBT/library reload, live edits, budget refusal, native restore, unchanged speed");h.succeed();
        }finally{spawned.forEach(Entity::discard);online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="external_entity_boundaries",timeoutTicks=60)
    public static void interaction_guards_removed_bindings_and_corrupt_data(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var online=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pig=new Pig(EntityType.PIG,level);CreatorWorkbenchService.start(server,data.resolve("entity-boundaries-"+UUID.randomUUID()));
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"physics\",\"type\":\"function\",\"ability\":\"physics\",\"parentId\":\"changed\",\"params\":{\"interactable\":false}}"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"changed\",\"to\":\"physics\",\"port\":\"next\",\"mount\":true}"));
            ExternalContentDelivery.give(a,doc,"entity-content");var definition=ExternalContentCompiler.compile(doc,"entity-content").entity();
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,definition.id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);level.addFreshEntity(pig);
            var bridge=mod.getHolderBridge();var san=VariableId.parse("entitycontent:san");var charge=VariableId.parse("entitycontent:charge");bridge.ofPlayer(a).set(san,50);bridge.ofPlayer(b).set(san,10);
            for(var player:List.of(a,b)){
                var attack=new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(player,pig);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(attack);
                var interact=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(player,net.minecraft.world.InteractionHand.MAIN_HAND,pig);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(interact);
                var precise=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific(player,net.minecraft.world.InteractionHand.MAIN_HAND,pig,net.minecraft.world.phys.Vec3.ZERO);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(precise);
                check(attack.isCanceled()==(player==b)&&interact.isCanceled()==(player==b)&&precise.isCanceled()==(player==b),"each player's attack and both native interaction paths obey selected form");
            }
            float health=pig.getHealth();check(!pig.hurt(level.damageSources().playerAttack(b),50)&&pig.getHealth()==health,"direct player damage cannot bypass non-interactable form");
            check(pig.hurt(level.damageSources().playerAttack(a),10)&&pig.getHealth()<health,"other player's interaction remains independent");
            var own=bridge.ofEntity(pig);own.removeExplicit(charge);ExternalContentDelivery.give(a,doc,"entity-content");BlueprintEntityRuntime.initialize(pig);
            check(!own.has(charge),"template update cannot restore removed instance binding");
            var saved=new CompoundTag();pig.save(saved);var restored=EntityType.loadEntityRecursive(saved,level,e->e);check(restored instanceof Pig,"removed binding saved");BlueprintEntityRuntime.initialize((Pig)restored);
            check(!bridge.ofEntity(restored).has(charge),"reload does not reseed removed binding");bridge.getHolderService().removeHolder(com.reality.core.holder.HolderType.ENTITY,restored.getStringUUID());restored.discard();
            var bad=new CompoundTag();bad.putInt("format",999);pig.getPersistentData().put("reality:temporary_modifiers",bad);var snapshot=pig.getPersistentData().copy();
            var fallback=BlueprintEntityRuntime.view(pig,b);check(fallback.selected().stateId()==null&&!fallback.properties().interactable()&&fallback.properties().drop().equals("none")&&snapshot.equals(pig.getPersistentData()),"corrupt data fails safely without rewriting source");
            RealityMod.LOGGER.info("EXTERNAL_ENTITY_BOUNDARIES_PASS per-player attack/interact guards, actual damage denial, hot edit and reload preserve removed bindings, corrupt NBT preserved");h.succeed();
        }finally{pig.discard();online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="external_entity_content",timeoutTicks=90)
    public static void spawn_egg_shared_body_per_player_properties_and_real_drops(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("entity-content-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.damageable=true;
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);var spawned=new ArrayList<Entity>();CreatorWorkbenchService.start(server,isolated);
        Runnable cleanup=()->{spawned.forEach(Entity::discard);online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=document();ExternalContentDelivery.give(a,doc,"entity-content");var egg=a.getMainHandItem();check(egg.is(Items.PIG_SPAWN_EGG),"root type produces the real spawn egg");
            var pos=h.absolutePos(new BlockPos(1,2,1));var entity=((SpawnEggItem)egg.getItem()).getType(egg).spawn(level,egg,a,pos,MobSpawnType.SPAWN_EGG,false,false);
            check(entity instanceof Pig,"vanilla egg spawn created one real base mob");spawned.add(entity);var pig=(Pig)entity;pig.setNoAi(true);pig.setNoGravity(true);
            var charge=VariableId.parse("entitycontent:charge");var san=VariableId.parse("entitycontent:san");var bridge=mod.getHolderBridge();
            bridge.ofPlayer(a).set(san,50);bridge.ofPlayer(b).set(san,10);var own=bridge.ofEntity(pig);check(own.get(charge)==1&&pig.getPersistentData().getBoolean(BlueprintEntityRuntime.INITIALIZED),"actual spawn seeded only entity partition once");
            double speed=pig.getAttributeValue(Attributes.MOVEMENT_SPEED);float nativeMax=pig.getMaxHealth();var identity=pig.getUUID();var snapshot=pig.getPersistentData().copy();
            long evaluations=BlueprintEntityRuntime.evaluations();
            for(int i=0;i<10_000;i++){var view=BlueprintEntityRuntime.view(pig,i%2==0?a:b);check(view.selected().appearance().equals(i%2==0?"minecraft:pig":"minecraft:villager"),"viewer-specific conditions include own values");}
            check(BlueprintEntityRuntime.evaluations()-evaluations<=2,"10000 two-view samples evaluate the graph at most twice");
            check(snapshot.equals(pig.getPersistentData())&&pig.getUUID().equals(identity)&&pig.getAttributeValue(Attributes.MOVEMENT_SPEED)==speed&&pig.getMaxHealth()==nativeMax,"10000 views do not mutate body identity, movement, health or entity NBT");
            check(EntityRuleResolver.maxHealth(EntityRealityService.resolve(pig,a),0)==100&&EntityRuleResolver.maxHealth(EntityRealityService.resolve(pig,b),0)==200,"same entity exposes independent health units");
            check(pig.hurt(level.damageSources().playerAttack(a),50),"real player damage accepted");check(Math.abs(pig.getHealth()/nativeMax-.5)<.001&&SharedEntityHealth.displayed(pig.getHealth(),nativeMax,200)==100,"A deals fifty; B sees one hundred left, shared ratio");
            // FakePlayer.tick() does not age the vanilla 60-tick login protection.
            var loginProtection=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");loginProtection.setAccessible(true);loginProtection.setInt(b,0);
            b.setHealth(20);check(b.hurt(level.damageSources().mobAttack(pig),1),"real mob damage accepted");check(b.getHealth()==13,"B-specific attack capability changes real damage");
            own.set(charge,7);var saved=new CompoundTag();check(pig.save(saved),"real entity saved");pig.discard();var loaded=EntityType.loadEntityRecursive(saved,level,e->e);check(loaded instanceof Pig&&level.addFreshEntity(loaded),"real entity reloaded");spawned.add(loaded);var restored=(Pig)loaded;
            check(restored.getUUID().equals(identity)&&bridge.ofEntity(restored).get(charge)==7&&restored.getHealth()/restored.getMaxHealth()==.5,"NBT restores values and shared ratio without reseeding");
            CreatorWorkbenchService.start(server,isolated);check(CreatorWorkbenchService.findEntity(server,ExternalContentCompiler.compile(doc,"entity-content").id()).isPresent(),"entity catalog survives service restart");
            check(BlueprintEntityRuntime.view(restored,b).properties().visual().professionLevel()==5,"resolved dress survives catalog reload");
            var area=new AABB(pos).inflate(3);level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area).forEach(Entity::discard);
            restored.invulnerableTime=0;check(restored.hurt(level.damageSources().playerAttack(b),1000),"real death accepted");
            h.runAfterDelay(2,()->{try{
                check(!restored.isAlive(),"one shared death");var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area);spawned.addAll(drops);
                check(drops.size()==1&&drops.getFirst().getItem().is(Items.DIAMOND)&&drops.getFirst().getItem().getCount()==1,"one killer-selected diamond drop, no per-observer duplication");
                RealityMod.LOGGER.info("EXTERNAL_ENTITY_CONTENT_PASS real egg, initial bindings, 10000 pure views, health ratio, per-player damage, native NBT, library restart and single real death loot");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    private ExternalEntityContentGameTests(){}
}

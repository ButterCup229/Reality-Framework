package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalBlockEventGameTests {
    private static final VariableId PLAYER=VariableId.parse("blockevent:player"),WORLD=VariableId.parse("blockevent:world"),OWN=VariableId.parse("blockevent:own");
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"blockevent:player","domain":"player","initial":0},{"id":"blockevent:world","domain":"world","initial":0},{"id":"blockevent:own","domain":"block","initial":0}],"canvas":{"boards":[{"id":"block-events","name":"方块玩家选择","nodes":[
      {"id":"root","type":"object","kind":"block","values":{"blockevent:own":0},"props":{"appearance":"minecraft:stone"}},
      {"id":"change","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"world","ref":"blockevent:world"}],"players":{"mode":"range","region":{"subject":"target","shape":"sphere","origin":"self","dimension":"*","radius":5}}},
      {"id":"interact","type":"trigger","event":"interact","players":{"mode":"user"}},
      {"id":"player-out","type":"effect","effect":"add","target":"target","ref":"blockevent:player","value":1},
      {"id":"self-out","type":"effect","effect":"add","target":"self","ref":"blockevent:own","value":1},
      {"id":"world-out","type":"effect","effect":"add","target":"world","ref":"blockevent:world","value":1}],"edges":[
      {"from":"root","to":"change","port":"next"},{"from":"change","to":"player-out","port":"next"},{"from":"change","to":"self-out","port":"next"},{"from":"change","to":"world-out","port":"next"},
      {"from":"root","to":"interact","port":"next"},{"from":"interact","to":"player-out","port":"next"}]}]}}}}
      """).getAsJsonObject();}
    @GameTest(template="empty",batch="external_block_events",timeoutTicks=100)
    public static void range_all_players_and_actual_user_share_causal_queue(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var c=new ExternalEditorGameTests.Actor(level);c.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,a,b,c);CreatorWorkbenchService.start(server,data.resolve("block-events-"+UUID.randomUUID()));
        var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);online.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(server,data);};
        try{
            for(var p:List.of(a,b,c))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            ExternalContentDelivery.give(a,document(),"block-events");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());
            var hit=new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false);
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,hit)).consumesAction(),"real placement succeeds");
            var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"placed block exists");
            b.setPos(pos.getX()+3,pos.getY(),pos.getZ());c.setPos(pos.getX()+12,pos.getY(),pos.getZ());
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var ch=mod.getHolderBridge().ofPlayer(c);var wh=mod.getHolderBridge().ofLevel(level);
            for(var holder:List.of(ah,bh,ch))holder.set(PLAYER,0);wh.set(WORLD,0);
            BlueprintBlockRuntime.observe(block);long captures=BlueprintBlockRuntime.captures();for(int i=0;i<10_000;i++)BlueprintBlockRuntime.tick(block);check(captures==BlueprintBlockRuntime.captures(),"idle block never captures graph inputs");
            wh.add(WORLD,1);
            h.runAfterDelay(5,()->{
                check(ah.get(PLAYER)==1&&bh.get(PLAYER)==1&&ch.get(PLAYER)==0,"range executes for both inside players only");check(wh.get(WORLD)==3&&block.get(OWN)==2,"world and self outputs settle per actual recipient; self-loop stops once");
                check(BlueprintBlockRuntime.interact(block,b),"actual B interaction executes");check(ah.get(PLAYER)==1&&bh.get(PLAYER)==2,"A is not reused as historic placer or user");
                wh.set(WORLD,3);
            });
            h.runAfterDelay(9,()->{
                check(block.get(OWN)==2,"same value doesn't create another root");
                wh.add(WORLD,1);
            });
            h.runAfterDelay(14,()->{try{
                check(ah.get(PLAYER)==2&&bh.get(PLAYER)==3&&block.get(OWN)==4&&wh.get(WORLD)==6,"independent change starts fresh for A and B");
                block.modifiers(List.of(new TemporaryModifier("qa","blockevent:own",10,level.getGameTime()+20)));block.set(OWN,20);check(block.get(OWN)==30,"block state sets base, preserves temporary status");
                var saved=block.saveWithFullMetadata(level.registryAccess());var restored=(BlueprintBlockEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos,block.getBlockState(),saved,level.registryAccess());restored.setLevel(level);check(restored.getRaw(OWN).orElseThrow()==20&&restored.get(OWN)==30&&restored.holderId().equals(block.holderId()),"block values, statuses and identity survive reload");
                BlueprintBlockRuntime.remove(block);check(!BlueprintBlockRuntime.active(),"unload removes subscription");
                RealityMod.LOGGER.info("EXTERNAL_BLOCK_EVENTS_PASS real placement, all range players, actual user, loop protection, 10000 idle samples, statuses and reload");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_range_combo",timeoutTicks=60)
    public static void range_combination_never_merges_actual_users(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var c=new ExternalEditorGameTests.Actor(level);var online=ExternalEditorGameTests.onlineForTest(server,a,b,c);CreatorWorkbenchService.start(server,data.resolve("block-range-combo-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);online.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(server,data);};
        try{var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var old=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(old.get(0));var event=old.get(1).getAsJsonObject();event.addProperty("event","interact");event.add("events",JsonParser.parseString("[\"interact\",\"interact\"]"));event.addProperty("eventMode","ordered");nodes.add(event);nodes.add(old.get(3));nodes.add(old.get(4));board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"change\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"player-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"self-out\",\"port\":\"next\"}]"));
            for(var p:List.of(a,b,c))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalContentDelivery.give(a,doc,"block-events");var item=BlueprintItem.definition(a.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());a.setPos(pos.getX()+1,pos.getY(),pos.getZ());b.setPos(pos.getX()+2,pos.getY(),pos.getZ());c.setPos(pos.getX()+12,pos.getY(),pos.getZ());var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var ch=mod.getHolderBridge().ofPlayer(c);for(var holder:List.of(ah,bh,ch))holder.set(PLAYER,0);
            java.util.function.BiConsumer<Integer,Runnable> later=(tick,action)->h.runAfterDelay(tick,()->{try{action.run();}catch(Throwable error){cleanup.run();throw error;}});
            later.accept(2,()->BlueprintBlockRuntime.interact(block,a));
            later.accept(4,()->{b.setPos(pos.getX()+12,pos.getY(),pos.getZ());c.setPos(pos.getX()+2,pos.getY(),pos.getZ());BlueprintBlockRuntime.interact(block,c);check(block.get(OWN)==0,"C cannot complete A progress");});
            later.accept(6,()->{BlueprintBlockRuntime.interact(block,a);check(ah.get(PLAYER)==1&&bh.get(PLAYER)==0&&ch.get(PLAYER)==0,"new recipient cannot inherit previous steps");b.setPos(pos.getX()+3,pos.getY(),pos.getZ());});
            later.accept(8,()->{try{BlueprintBlockRuntime.interact(block,a);check(ah.get(PLAYER)==1&&bh.get(PLAYER)==1&&ch.get(PLAYER)==1&&block.get(OWN)==3,"per user and per recipient progress settle separately");RealityMod.LOGGER.info("EXTERNAL_BLOCK_RANGE_COMBO_PASS actual user and recipient isolation, reentry and per recipient settlement");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_spatial",timeoutTicks=75)
    public static void spatial_block_keeps_departing_player_and_resets_on_unload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var online=ExternalEditorGameTests.onlineForTest(server,a,b);
        CreatorWorkbenchService.start(server,data.resolve("block-spatial-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var old=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(old.get(0));var event=old.get(1).getAsJsonObject();event.addProperty("event","leave_range");event.add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"leave\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}}"));nodes.add(event);nodes.add(old.get(3));nodes.add(old.get(4));board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"change\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"player-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"self-out\",\"port\":\"next\"}]"));
            // Both regions are crossed in one movement; their shared cards still settle once.
            var parallel=event.deepCopy();parallel.addProperty("id","parallel");parallel.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("radius",6);nodes.add(parallel);
            for(String[] link:List.of(new String[]{"root","parallel"},new String[]{"parallel","player-out"},new String[]{"parallel","self-out"})){var edge=new JsonObject();edge.addProperty("from",link[0]);edge.addProperty("to",link[1]);edge.addProperty("port","next");board.getAsJsonArray("edges").add(edge);}
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalContentDelivery.give(a,doc,"block-events");var item=BlueprintItem.definition(a.getMainHandItem(),level).orElseThrow();check(item.placements().values().iterator().next().events().size()==2,"independent spatial entries remain distinct");level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());a.setPos(pos.getX()+1,pos.getY(),pos.getZ());b.setPos(pos.getX()+2,pos.getY(),pos.getZ());var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);ah.set(PLAYER,0);bh.set(PLAYER,0);
            java.util.function.BiConsumer<Integer,Runnable> later=(tick,action)->h.runAfterDelay(tick,()->{try{action.run();}catch(Throwable error){cleanup.run();throw error;}});
            later.accept(3,()->{check(block.get(OWN)==0,"first observation emits nothing");BlueprintBlockRuntime.tick(block);long captures=BlueprintBlockRuntime.captures();for(int i=0;i<1000;i++)BlueprintBlockRuntime.tick(block);check(captures==BlueprintBlockRuntime.captures(),"same tick doesn't allocate snapshots");b.setPos(pos.getX()+12,pos.getY(),pos.getZ());});
            later.accept(6,()->{check(ah.get(PLAYER)==0&&bh.get(PLAYER)==1&&block.get(OWN)==1,"departed B selected from previous audience; parallel regions do not double shared outputs");b.setPos(pos.getX()+2,pos.getY(),pos.getZ());});
            later.accept(9,()->{BlueprintBlockRuntime.remove(block);b.setPos(pos.getX()+12,pos.getY(),pos.getZ());});
            later.accept(12,()->{try{check(bh.get(PLAYER)==1&&block.get(OWN)==1,"reload establishes baseline, never catches up an unobserved leave");RealityMod.LOGGER.info("EXTERNAL_BLOCK_SPATIAL_PASS real target departure, A/B isolation, shared parallel output, unload baseline and 1000 idle polls");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_tick",timeoutTicks=90)
    public static void interval_and_status_expiry_are_not_render_events(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;
        CreatorWorkbenchService.start(server,data.resolve("block-tick-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);actor.discard();CreatorWorkbenchService.start(server,data);};
        try{var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            var nodes=new JsonArray();nodes.add(board.getAsJsonArray("nodes").get(0));nodes.add(JsonParser.parseString("{\"id\":\"tick\",\"type\":\"trigger\",\"event\":\"tick\",\"ticks\":5,\"players\":{\"mode\":\"none\"}}"));nodes.add(board.getAsJsonArray("nodes").get(4));
            board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"tick\",\"port\":\"next\"},{\"from\":\"tick\",\"to\":\"self-out\",\"port\":\"next\"}]"));
            ExternalContentDelivery.give(actor,doc,"block-events");var item=BlueprintItem.definition(actor.getMainHandItem(),level).orElseThrow();var definition=item.placements().values().iterator().next();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,definition,actor.getMainHandItem());BlueprintBlockRuntime.observe(block);
            block.modifiers(List.of(new TemporaryModifier("qa","blockevent:own",10,level.getGameTime()+7)));
            for(int i=0;i<1000;i++)block.resolve(actor);check(block.getRaw(OWN).orElseThrow()==0,"render/resolve cannot advance tick");
            h.runAfterDelay(13,()->{try{check(block.getRaw(OWN).orElseThrow()==2&&block.get(OWN)==2&&block.modifiers().isEmpty(),"real 5-tick period runs twice; status expires");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_sustain",timeoutTicks=90)
    public static void sustained_block_stops_on_unload_and_keeps_progress_private(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b);CreatorWorkbenchService.start(server,data.resolve("block-sustain-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var old=board.getAsJsonArray("nodes");var nodes=new JsonArray();for(int i:new int[]{0,1,3,4,5})nodes.add(old.get(i));board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"change\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"player-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"self-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"world-out\",\"port\":\"next\"}]"));
            nodes.get(1).getAsJsonObject().addProperty("event","sustain");for(int i=2;i<5;i++){var n=nodes.get(i).getAsJsonObject();n.addProperty("effect",i==2?"status":"buff");n.addProperty("text",i==2?"minecraft:strength":"blockevent:field");n.addProperty("duration",20);n.addProperty("enabled",true);}
            ExternalContentDelivery.give(a,doc,"block-events");var item=BlueprintItem.definition(a.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());
            a.setPos(Vec3.atCenterOf(pos).add(1,0,0));b.setPos(Vec3.atCenterOf(pos).add(2,0,0));mod.getHolderBridge().ofLevel(level).set(WORLD,0);
            h.onEachTick(()->{a.stepNativeEffects();b.stepNativeEffects();});
            h.runAfterDelay(4,()->{check(a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&block.get(OWN)==1&&mod.getHolderBridge().ofLevel(level).get(WORLD)==1,"both range players renew, same temporary ID refreshes rather than stacking");long count=BlueprintBlockRuntime.captures();for(int i=0;i<1000;i++){block.resolve(a);BlueprintBlockRuntime.tick(block);}check(count==BlueprintBlockRuntime.captures(),"same tick polling and pure views don't renew or recapture");check(!block.getUpdateTag(level.registryAccess()).contains("sustainHalted"),"private failure records never reach clients");});
            h.runAfterDelay(26,()->{check(a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&block.get(OWN)==1,"loaded body renews beyond initial duration");level.removeBlock(pos,false);});
            h.runAfterDelay(28,()->check(a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"source removal doesn't strip remaining native status"));
            h.runAfterDelay(50,()->{try{check(!a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&!b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&mod.getHolderBridge().ofLevel(level).get(WORLD)==0,"removed block no longer renews player/world state");RealityMod.LOGGER.info("EXTERNAL_BLOCK_SUSTAIN_PASS explicit range, self/world temporary states, once-per-tick sampling, private diagnostics and native expiry after removal");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_break",timeoutTicks=80)
    public static void block_break_outputs_wait_for_actual_removal(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        CreatorWorkbenchService.start(server,data.resolve("block-break-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));boolean[] cancel={true};
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> protect=e->{if(e.getPlayer()==actor&&cancel[0])e.setCanceled(true);};net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,protect);
        try{var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var nodes=board.getAsJsonArray("nodes");
            nodes.get(1).getAsJsonObject().addProperty("event","break");nodes.get(1).getAsJsonObject().add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
            ExternalContentDelivery.give(actor,doc,"block-events");var item=BlueprintItem.definition(actor.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),actor.getMainHandItem());
            var player=mod.getHolderBridge().ofPlayer(actor);var world=mod.getHolderBridge().ofLevel(level);player.set(PLAYER,0);world.set(WORLD,0);
            actor.setItemInHand(InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
            check(!actor.gameMode.destroyBlock(pos)&&player.get(PLAYER)==0&&world.get(WORLD)==0,"late canceled break leaves every output untouched");
            cancel[0]=false;check(actor.gameMode.destroyBlock(pos)&&level.getBlockState(pos).isAir(),"actual break succeeds");
            check(player.get(PLAYER)==1&&world.get(WORLD)==1&&block.get(OWN)==0,"player/world run once after removal; removed self not modified");
            check(!BlueprintBlockRuntime.active(),"removed block no longer listens to its world output");h.succeed();RealityMod.LOGGER.info("EXTERNAL_BLOCK_BREAK_PASS native removal, late protection, original block snapshot and nonexistent self skipped");
        }finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(protect);level.removeBlock(pos,false);actor.discard();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="external_block_combination",timeoutTicks=90)
    public static void combination_progress_is_per_user_persistent_and_not_consumed_on_failure(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        CreatorWorkbenchService.start(server,data.resolve("block-combinations-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));var copyPos=h.absolutePos(new BlockPos(3,2,1));
        Runnable cleanup=()->{level.removeBlock(pos,false);level.removeBlock(copyPos,false);a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var source=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(source.get(0));
            nodes.add(JsonParser.parseString("{\"id\":\"combo\",\"type\":\"trigger\",\"event\":\"interact\",\"events\":[\"interact\",\"interact\"],\"eventMode\":\"ordered\",\"players\":{\"mode\":\"user\"}}"));nodes.add(source.get(3));board.add("nodes",nodes);
            board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"combo\",\"port\":\"next\"},{\"from\":\"combo\",\"to\":\"player-out\",\"port\":\"next\"}]"));
            ExternalContentDelivery.give(a,doc,"block-events");var item=BlueprintItem.definition(a.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);ah.set(PLAYER,0);bh.set(PLAYER,0);
            check(BlueprintBlockRuntime.interact(block,a),"first partial event consumes interaction");BlueprintBlockRuntime.interact(block,a);check(ah.get(PLAYER)==0,"same-click fallback cannot count as second step");
            check(BlueprintBlockRuntime.interact(block,b)&&bh.get(PLAYER)==0,"B starts own progress, cannot finish A's group");
            var saved=block.saveWithFullMetadata(level.registryAccess());check(!block.getUpdateTag(level.registryAccess()).contains("combinations"),"private user progress not sent to client");
            var restored=(BlueprintBlockEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos,block.getBlockState(),saved,level.registryAccess());restored.setLevel(level);block.setRemoved();level.setBlockEntity(restored);
            var copy=(BlueprintBlockEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(copyPos,block.getBlockState(),saved,level.registryAccess());level.setBlockAndUpdate(copyPos,BlueprintBlocks.BLOCK.get().defaultBlockState());copy.setLevel(level);level.setBlockEntity(copy);check(!copy.holderId().equals(restored.holderId()),"physical copy rekeys identity");
            ah.removeExplicit(PLAYER);
            h.runAfterDelay(2,()->{check(!BlueprintBlockRuntime.interact(restored,a),"missing binding rejects output");ah.set(PLAYER,0);});
            h.runAfterDelay(4,()->{check(BlueprintBlockRuntime.interact(restored,a)&&ah.get(PLAYER)==1,"failed output retained prior step across reload");check(BlueprintBlockRuntime.interact(copy,a)&&ah.get(PLAYER)==1,"copied block must start empty progress");});
            h.runAfterDelay(6,()->{try{check(BlueprintBlockRuntime.interact(restored,b)&&bh.get(PLAYER)==1,"B's independent progress survived reload");check(BlueprintBlockRuntime.interact(restored,a)&&ah.get(PLAYER)==1,"completed A group starts next round");RealityMod.LOGGER.info("EXTERNAL_BLOCK_COMBINATIONS_PASS per-user, physical copy, restart NBT, same-click guard, failed output retry");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_range_timer",timeoutTicks=90)
    public static void timer_targets_all_selected_players_without_an_actor(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var c=new ExternalEditorGameTests.Actor(level);c.admin=true;
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b,c);CreatorWorkbenchService.start(server,data.resolve("block-range-timer-"+UUID.randomUUID()));var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);offline.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(server,data);};
        try{for(var p:List.of(a,b,c))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var source=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(source.get(0));var trigger=source.get(1).getAsJsonObject();trigger.addProperty("event","tick");trigger.addProperty("ticks",5);nodes.add(trigger);nodes.add(source.get(3));board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"change\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"player-out\",\"port\":\"next\"}]"));
            ExternalContentDelivery.give(a,doc,"block-events");var item=BlueprintItem.definition(a.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());BlueprintBlockRuntime.observe(block);
            a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());c.setPos(pos.getX()+12,pos.getY(),pos.getZ());for(var p:List.of(a,b,c))mod.getHolderBridge().ofPlayer(p).set(PLAYER,0);
            h.runAfterDelay(12,()->{try{check(mod.getHolderBridge().ofPlayer(a).get(PLAYER)==2&&mod.getHolderBridge().ofPlayer(b).get(PLAYER)==2&&mod.getHolderBridge().ofPlayer(c).get(PLAYER)==0,"timer applies separately to A and B, not C; no imaginary actor");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_timer_modes",timeoutTicks=100)
    public static void timer_modes_limit_repeat_and_survive_reload_and_frozen_day(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;
        long oldTime=level.getDayTime(),started=level.getGameTime();boolean oldCycle=level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,server);level.setDayTime(6000);
        CreatorWorkbenchService.start(server,data.resolve("block-clock-modes-"+UUID.randomUUID()));var blocks=new LinkedHashMap<String,BlueprintBlockEntity>();
        Runnable cleanup=()->{blocks.values().forEach(b->level.removeBlock(b.getBlockPos(),false));level.setDayTime(oldTime+(oldCycle?level.getGameTime()-started:0));level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(oldCycle,server);actor.discard();CreatorWorkbenchService.start(server,data);};
        try{int x=1;for(String mode:List.of("once","interval","daily","window")){
            var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id","clock-"+mode);var source=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(source.get(0));nodes.add(source.get(4));
            nodes.add(JsonParser.parseString("{\"id\":\"clock\",\"type\":\"function\",\"ability\":\"tick\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"timerMode\":\""+mode+"\",\"timeUnit\":\"tick\",\"interval\":3,\"delay\":3,\"repeat\":"+(mode.equals("daily")?0:2)+",\"dayTime\":6000,\"windowStart\":5000,\"windowEnd\":7000}}"));board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"clock\",\"port\":\"next\",\"mount\":true},{\"from\":\"clock\",\"to\":\"self-out\",\"port\":\"next\"}]"));
            ExternalContentDelivery.give(actor,doc,"clock-"+mode);var item=BlueprintItem.definition(actor.getMainHandItem(),level).orElseThrow();var pos=h.absolutePos(new BlockPos(x++,2,1));level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),actor.getMainHandItem());BlueprintBlockRuntime.observe(block);blocks.put(mode,block);
        }
        h.runAfterDelay(12,()->{
            check(blocks.get("once").get(OWN)==1&&blocks.get("interval").get(OWN)==2&&blocks.get("window").get(OWN)==2,"once, interval, window and repeat count are real clocks");check(blocks.get("daily").get(OWN)==1,"frozen noon cannot trigger every tick");
            for(var entry:blocks.entrySet()){var block=entry.getValue();var saved=block.saveWithFullMetadata(level.registryAccess());var restored=(BlueprintBlockEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(block.getBlockPos(),block.getBlockState(),saved,level.registryAccess());restored.setLevel(level);block.setRemoved();level.setBlockEntity(restored);entry.setValue(restored);}
        });
        h.runAfterDelay(17,()->{check(blocks.get("once").get(OWN)==1&&blocks.get("daily").get(OWN)==1&&blocks.get("interval").get(OWN)==2,"reload preserves exhausted and daily clocks");level.setDayTime(30000);});
        h.runAfterDelay(21,()->{try{check(blocks.get("daily").get(OWN)==2,"next actual day fires once");RealityMod.LOGGER.info("EXTERNAL_BLOCK_TIMERS_PASS all modes, finite repeat, reload, frozen-day deduplication");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_delayed_range",timeoutTicks=120)
    public static void delayed_range_retains_original_actor_targets_and_physical_block(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var queue=data.resolve("block-delayed-range-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var c=new ExternalEditorGameTests.Actor(level);c.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a,b,c);
        CreatorWorkbenchService.start(server,queue);var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);offline.run();a.discard();b.discard();c.discard();CreatorWorkbenchService.start(server,data);};
        try{for(var p:List.of(a,b,c))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var source=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(source.get(0));var trigger=source.get(1).getAsJsonObject();trigger.addProperty("event","interact");trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":12,\"exit\":\"continue\"}}"));nodes.add(trigger);nodes.add(source.get(3));nodes.add(source.get(4));nodes.add(source.get(5));nodes.add(JsonParser.parseString("{\"id\":\"actor-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"actor\",\"ref\":\"blockevent:player\",\"value\":5}"));board.add("nodes",nodes);
            board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"change\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"player-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"self-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"world-out\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"actor-out\",\"port\":\"next\"}]"));
            var parallel=trigger.deepCopy();parallel.addProperty("id","parallel");nodes.add(parallel);var sharedEdges=board.getAsJsonArray("edges").deepCopy();for(var raw:sharedEdges){var edge=raw.getAsJsonObject();if(edge.get("from").getAsString().equals("change"))edge.addProperty("from","parallel");if(edge.get("to").getAsString().equals("change"))edge.addProperty("to","parallel");board.getAsJsonArray("edges").add(edge);}
            ExternalContentDelivery.give(a,doc,"block-events");var item=BlueprintItem.definition(a.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());
            a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());c.setPos(pos.getX()+12,pos.getY(),pos.getZ());var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var ch=mod.getHolderBridge().ofPlayer(c);var world=mod.getHolderBridge().ofLevel(level);for(var holder:List.of(ah,bh,ch))holder.set(PLAYER,0);world.set(WORLD,0);
            check(BlueprintBlockRuntime.interact(block,a)&&BlueprintDeferredRuntime.rows().size()==4,"A retains both parallel waits for each originally selected player");check(BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::group).distinct().count()==2,"A's parallel waits form one causal group per original target");
            BlueprintBlockRuntime.interact(block,a);check(BlueprintDeferredRuntime.rows().size()==4,"A cannot start another wait while A's original waits are pending");
            BlueprintBlockRuntime.interact(block,b);check(BlueprintDeferredRuntime.rows().size()==8&&ah.get(PLAYER)==0&&bh.get(PLAYER)==0&&world.get(WORLD)==0,"B participates independently without immediate output");check(BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::group).distinct().count()==4,"A and B each retain a separate causal group per original target");
            BlueprintDeferredRuntime.start(server,queue);check(BlueprintDeferredRuntime.rows().size()==8,"restart preserves both participants' waits, pulse and roles");
            level.removeBlock(pos,false);level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var replacement=(BlueprintBlockEntity)level.getBlockEntity(pos);replacement.initialize(item,item.placements().values().iterator().next(),a.getMainHandItem());check(!replacement.holderId().equals(block.holderId()),"same-template replacement has distinct identity");
            a.setPos(pos.getX()+12,pos.getY(),pos.getZ());b.setPos(pos.getX()+13,pos.getY(),pos.getZ());c.setPos(pos.getX()+2,pos.getY(),pos.getZ());
            h.runAfterDelay(20,()->{try{check(ah.get(PLAYER)==12&&bh.get(PLAYER)==12&&ch.get(PLAYER)==0,"independent A/B actors and original A/B targets retained; parallel shared effects execute once per participant and target");check(world.get(WORLD)==4&&replacement.get(OWN)==0,"per-participant and per-recipient world output, no writes to replacement block");check(BlueprintDeferredRuntime.rows().isEmpty(),"completed groups removed once");RealityMod.LOGGER.info("EXTERNAL_BLOCK_DELAY_PASS independent A/B participants, same-participant wait exclusion, fixed range recipients, durable causal groups, shared-output dedup, replacement isolation and missing-self skip");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_block_delayed_combo",timeoutTicks=120)
    public static void combination_wait_blocks_new_steps_and_range_cancel_consumes_no_output(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var queue=data.resolve("block-delay-combo-"+UUID.randomUUID());var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,actor);
        CreatorWorkbenchService.start(server,queue);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());var pos=h.absolutePos(new BlockPos(1,2,1));Runnable cleanup=()->{level.removeBlock(pos,false);offline.run();actor.discard();CreatorWorkbenchService.start(server,data);};
        try{var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var source=board.getAsJsonArray("nodes");var nodes=new JsonArray();nodes.add(source.get(0));var trigger=source.get(2).getAsJsonObject();trigger.add("events",JsonParser.parseString("[\"interact\",\"interact\"]"));trigger.addProperty("eventMode","ordered");trigger.add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"cancel\"}}"));nodes.add(trigger);nodes.add(source.get(3));board.add("nodes",nodes);board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"interact\",\"port\":\"next\"},{\"from\":\"interact\",\"to\":\"player-out\",\"port\":\"next\"}]"));
            ExternalContentDelivery.give(actor,doc,"block-events");var item=BlueprintItem.definition(actor.getMainHandItem(),level).orElseThrow();level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),actor.getMainHandItem());actor.setPos(pos.getX()+2,pos.getY(),pos.getZ());var holder=mod.getHolderBridge().ofPlayer(actor);holder.set(PLAYER,0);
            check(BlueprintBlockRuntime.interact(block,actor)&&BlueprintDeferredRuntime.rows().isEmpty(),"first step does not start wait");
            h.runAfterDelay(2,()->{check(BlueprintBlockRuntime.interact(block,actor)&&BlueprintDeferredRuntime.rows().size()==1,"completed pair starts one wait");});
            h.runAfterDelay(3,()->{BlueprintBlockRuntime.interact(block,actor);actor.setPos(pos.getX()+12,pos.getY(),pos.getZ());});
            h.runAfterDelay(5,()->{check(BlueprintDeferredRuntime.rows().isEmpty()&&holder.get(PLAYER)==0,"range exit cancels without outputs");actor.setPos(pos.getX()+2,pos.getY(),pos.getZ());BlueprintBlockRuntime.interact(block,actor);check(BlueprintDeferredRuntime.rows().isEmpty(),"click during previous wait did not accrue next pair");});
            h.runAfterDelay(7,()->{BlueprintBlockRuntime.interact(block,actor);check(BlueprintDeferredRuntime.rows().size()==1,"second pair starts fresh");BlueprintDeferredRuntime.start(server,queue);});
            h.runAfterDelay(16,()->{try{check(holder.get(PLAYER)==1&&BlueprintDeferredRuntime.rows().isEmpty(),"persisted combination wait completes once");RealityMod.LOGGER.info("EXTERNAL_BLOCK_DELAY_COMBINATION_PASS original user, no collection while pending, spatial cancellation, restart and one completion");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

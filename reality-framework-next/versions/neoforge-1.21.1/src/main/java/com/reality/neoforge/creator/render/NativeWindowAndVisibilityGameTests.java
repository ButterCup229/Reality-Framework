package com.reality.neoforge.creator.render;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.content.ExternalItemInstanceEditor;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.player.PlayerViewTracker;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import com.reality.neoforge.network.peek.PeekRequestPayload;
import com.reality.neoforge.peek.NativePeekWindows;
import com.reality.neoforge.peek.PeekProjectionService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_multi_qa")
@PrefixGameTestTemplate(false)
public final class NativeWindowAndVisibilityGameTests {
    private static void check(boolean passed,String message){if(!passed)throw new GameTestAssertException(message);}
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject read(ExternalEditorGameTests.Actor actor,JsonObject selection,JsonObject draft)throws Exception{
        var request=new JsonObject();request.addProperty("operation","read");request.add("locator",selection.get("itemLocator"));
        return ExternalItemInstanceEditor.execute(actor,request,draft);
    }
    private static JsonObject command(JsonObject receipt,String op){
        var request=new JsonObject();request.addProperty("operation",op);request.add("locator",receipt.get("locator"));
        request.add("expectedRevision",receipt.get("revision"));request.add("expectedHash",receipt.get("effectiveHash"));
        request.add("boardId",receipt.get("boardId"));request.add("document",receipt.get("document"));return request;
    }
    private static JsonObject bindWindow(ExternalEditorGameTests.Actor actor,ItemStack stack)throws Exception{
        actor.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var draft=PublishedPeekGameTests.document();
        var receipt=read(actor,ExternalItemInstanceEditor.openHeld(actor),draft);
        check(receipt.get("editable").getAsBoolean()&&receipt.get("wholeStack").getAsBoolean(),"F8 opens editable authoring for selected stack");
        var root=board(receipt.getAsJsonObject("document"));var original=board(draft);
        check(root.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").get("appearance").getAsString().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()),"native registry identity seeds appearance");
        var effect=original.getAsJsonArray("nodes").get(1).getAsJsonObject().deepCopy();
        effect.remove("parentId");effect.remove("ability");effect.addProperty("type","effect");effect.addProperty("effect","peek");
        var edge=original.getAsJsonArray("edges").get(0).getAsJsonObject().deepCopy();edge.remove("mount");
        root.getAsJsonArray("nodes").add(effect);root.getAsJsonArray("edges").add(edge);
        var applied=ExternalItemInstanceEditor.execute(actor,command(receipt,"apply"),draft);
        check(applied.get("editable").getAsBoolean()&&applied.get("mode").getAsString().equals("override"),"exact same board reopens after apply");
        return applied;
    }
    @GameTest(template="empty",batch="native_held_window",timeoutTicks=160)
    public static void native_stack_placed_window_and_real_watch(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;
        var offline=ExternalEditorGameTests.onlineForTest(server,actor);var pos=h.absolutePos(new BlockPos(1,2,1));var original=level.getBlockState(pos);
        try{
            CreatorWorkbenchService.start(server,root.resolve("native-peek-"+UUID.randomUUID()));actor.moveTo(pos.getCenter().add(1,0,0));
            var other=new ItemStack(Items.GLASS,8);actor.getInventory().setItem(9,other);
            var stack=new ItemStack(Items.GLASS,8);var applied=bindWindow(actor,stack);
            check(actor.getMainHandItem()==stack&&stack.getCount()==8&&BlueprintItem.definition(stack,level).isPresent(),"F8 applies to the selected whole stack");
            check(other.getCount()==8&&BlueprintItem.definition(other,level).isEmpty(),"same registry item in another slot is independent");
            var hand=new PeekRequestPayload(1,0,BlockPos.ZERO,List.of(),List.of());
            check(PeekProjectionService.source(actor,hand)!=null,"ordinary bound item supplies its profile");
            level.setBlockAndUpdate(pos,Blocks.GLASS.defaultBlockState());NativePeekWindows.placed(actor,pos,level.getBlockState(pos),stack);
            var placed=new PeekRequestPayload(2,2,pos,List.of(),List.of());
            check(PeekProjectionService.source(actor,placed)!=null,"bound placed native window resolves without an RF block entity");
            level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());level.setBlockAndUpdate(pos,Blocks.GLASS.defaultBlockState());
            check(PeekProjectionService.source(actor,placed)==null,"a replacement at the same coordinate does not inherit the window");
            actor.setItemInHand(InteractionHand.MAIN_HAND,other);boolean stale=false;
            try{ExternalItemInstanceEditor.execute(actor,command(applied,"restore"),null);}catch(IllegalStateException expected){stale=true;}
            check(stale&&BlueprintItem.definition(other,level).isEmpty(),"stale lease cannot mutate a look-alike");
            actor.setItemInHand(InteractionHand.MAIN_HAND,stack);
            var again=read(actor,ExternalItemInstanceEditor.openHeld(actor),null);
            ExternalItemInstanceEditor.execute(actor,command(again,"restore"),null);
            check(BlueprintItem.definition(stack,level).isEmpty()&&stack.is(Items.GLASS)&&stack.getCount()==8,"restore drops only the local authored override");
            var watch=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("reality:timepiece")));bindWindow(actor,watch);
            check(PeekProjectionService.source(actor,hand)==null,"closed timepiece cannot authorize alternate values");
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,watch,t->t.putBoolean("reality:timepiece_open",true));
            check(PeekProjectionService.source(actor,hand)!=null,"real open timepiece uses its F8-authored profile");
            RealityMod.LOGGER.info("NATIVE_HELD_WINDOW_PASS");h.succeed();
        }finally{level.setBlockAndUpdate(pos,original);offline.run();actor.discard();CreatorWorkbenchService.start(server,root);}
    }
    private static boolean hidden(net.minecraft.server.level.ServerPlayer viewer,net.minecraft.server.level.ServerPlayer target){
        return PlayerViewTracker.project(viewer,target).stream().anyMatch(entry->entry.kind().equals("hide")&&entry.enabled());
    }

    @GameTest(template="empty",batch="observer_hide_pulses",timeoutTicks=120)
    public static void timed_and_permanent_hide_respect_live_viewers(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("hide-pulses-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;
        var target=new ExternalEditorGameTests.Actor(level);var peer=new ExternalEditorGameTests.Actor(level);
        var offline=ExternalEditorGameTests.onlineForTest(server,actor,target,peer);
        Runnable cleanup=()->{offline.run();for(var p:List.of(actor,target,peer))p.discard();ExternalRuleService.start(server,root);};
        try{
            ExternalRuleService.start(server,isolated);
            for(var p:List.of(actor,target,peer)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.moveTo(h.absolutePos(BlockPos.ZERO).getCenter());}
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"visibility:pulse","name":"B","domain":"player","initial":0}],"canvas":{"boards":[{"id":"pulse","name":"隐藏","enabled":true,"nodes":[
                {"id":"p","type":"object","kind":"player"},{"id":"e","type":"trigger","event":"eat"},
                {"id":"h","type":"effect","effect":"hide","target":"target","range":"loaded","hideMode":"timed","displayTicks":8,
                 "hideTargetMode":"value","hideVariable":"visibility:pulse","hideViewerCheck":{"mode":"all","conditions":[{"source":"observer","op":"has","ref":"visibility:pulse"}]}}],
                "edges":[{"from":"p","to":"e","port":"next"},{"from":"e","to":"h","port":"next"}]}]}}}}
                """).getAsJsonObject();
            var id="external:"+ExternalRuleService.publish(actor,doc,"pulse").get("id").getAsString();
            ExternalRuleService.setEnabled(id,true);
            var binding=VariableId.parse("visibility:pulse");var holders=mod.getHolderBridge();
            holders.ofPlayer(target).set(binding,0);holders.ofPlayer(peer).set(binding,1);
            var dimension=level.dimension().location().toString();
            check(!hidden(actor,target),"a timed rule waits for the real event");
            ExternalRuleService.dispatch("eat",actor,dimension);
            check(hidden(actor,target)&&!hidden(peer,target)&&!hidden(target,actor),"event can hide a different target from the triggering player");
            h.runAfterDelay(4,()->ExternalRuleService.dispatch("eat",actor,dimension));
            h.runAfterDelay(9,()->check(hidden(actor,target),"another trigger resets the timer"));
            h.runAfterDelay(15,()->{try{
                check(!hidden(actor,target),"timer expires without further input");
                board(doc).getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("hideMode","permanent");
                ExternalRuleService.publish(actor,doc,"pulse");ExternalRuleService.setEnabled(id,true);
                ExternalRuleService.dispatch("eat",actor,dimension);
                check(hidden(actor,target),"permanent pulse is active");
                ExternalRuleService.start(server,isolated);
                check(hidden(actor,target),"permanent pulse survives store restart");
                holders.ofPlayer(actor).set(binding,0);check(!hidden(actor,target),"allow-list still observes binding changes after permanent activation");
                holders.ofPlayer(actor).removeExplicit(binding);ExternalRuleService.setEnabled(id,false);
                check(!hidden(actor,target),"disabling the source restores visibility");
                RealityMod.LOGGER.info("OBSERVER_HIDE_TIMED_PERMANENT_PASS");h.succeed();
            }catch(Exception error){throw new IllegalStateException(error);}finally{cleanup.run();}});
        }catch(Exception|AssertionError error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="observer_hide",timeoutTicks=80)
    public static void missing_observer_hides_only_target_with_binding(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var observer=new ExternalEditorGameTests.Actor(level);observer.admin=true;var target=new ExternalEditorGameTests.Actor(level);var third=new ExternalEditorGameTests.Actor(level);
        var players=List.of(observer,target,third);var offline=ExternalEditorGameTests.onlineForTest(server,observer,target,third);
        try{
            ExternalRuleService.start(server,root.resolve("hide-observed-"+UUID.randomUUID()));
            for(var p:players){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.moveTo(h.absolutePos(BlockPos.ZERO).getCenter());}
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"visibility:b","name":"B","domain":"player","initial":0}],"canvas":{"boards":[{"id":"hidden","name":"实体隐藏","enabled":true,"nodes":[
                {"id":"p","type":"object","kind":"player"},{"id":"check","type":"check","priority":0,"mode":"all","conditions":[
                {"source":"observer","ref":"visibility:b","op":"missing"},{"source":"target","ref":"visibility:b","op":"has"}]},
                {"id":"change","type":"trigger","events":["change"],"watchMode":"selected","watches":[{"source":"target","ref":"visibility:b"}]},
                {"id":"h","type":"effect","effect":"hide","target":"target","range":"loaded"}],
                "edges":[{"from":"p","to":"check","port":"next"},{"from":"check","to":"change","port":"yes"},{"from":"change","to":"h","port":"next"}]}]}}}}
                """).getAsJsonObject();
            ExternalRuleService.publish(observer,doc,"hidden");
            var b=VariableId.parse("visibility:b");var holders=mod.getHolderBridge();
            holders.ofPlayer(target).set(b,0);
            check(PlayerViewTracker.project(observer,target).stream().anyMatch(e->e.key().equals("hide")&&e.enabled()),"missing B hides target even when bound B equals zero");
            check(PlayerViewTracker.project(target,observer).isEmpty()&&PlayerViewTracker.project(observer,third).isEmpty(),"reverse direction and unbound targets remain visible");
            holders.ofPlayer(third).set(b,7);check(PlayerViewTracker.project(third,target).isEmpty()&&PlayerViewTracker.project(target,third).isEmpty(),"two B-holders see each other");
            var nodes=board(doc).getAsJsonArray("nodes");
            var hide=nodes.get(3).getAsJsonObject();hide.addProperty("hideTargetMode","player");hide.addProperty("hidePlayer",target.getUUID().toString());
            ExternalRuleService.publish(observer,doc,"hidden");
            check(PlayerViewTracker.project(observer,target).stream().anyMatch(e->e.key().equals("hide"))&&PlayerViewTracker.project(observer,third).isEmpty(),"effect pins only the named physical target, with no ID on the check");
            nodes.get(1).getAsJsonObject().getAsJsonArray("conditions").remove(1);
            hide.addProperty("hideTargetMode","value");hide.addProperty("hideVariable","visibility:b");
            ExternalRuleService.publish(observer,doc,"hidden");
            check(PlayerViewTracker.project(observer,target).stream().anyMatch(e->e.key().equals("hide"))&&PlayerViewTracker.project(observer,third).stream().anyMatch(e->e.key().equals("hide")),"effect can select B holders independently of the observer-only check");
            holders.ofPlayer(observer).set(b,0);check(PlayerViewTracker.project(observer,target).isEmpty(),"acquiring B restores target");
            holders.ofPlayer(observer).removeExplicit(b);holders.ofPlayer(target).removeExplicit(b);
            check(PlayerViewTracker.project(observer,target).isEmpty()&&!target.isInvisible()&&target.isAlive(),"losing target B restores normal display with no entity changes");
            // Direct trigger -> hide, no upstream check: the target and the person looking at it are independent.
            nodes.asList().removeIf(e->e.getAsJsonObject().get("id").getAsString().equals("check"));
            board(doc).add("edges",JsonParser.parseString("[{\"from\":\"p\",\"to\":\"change\",\"port\":\"next\"},{\"from\":\"change\",\"to\":\"h\",\"port\":\"next\"}]"));
            hide.add("hideViewerCheck",JsonParser.parseString("""
                    {"mode":"all","conditions":[{"source":"observer","op":"has","ref":"visibility:b"}]}
                    """));
            ExternalRuleService.publish(observer,doc,"hidden");
            holders.ofPlayer(third).removeExplicit(b);
            check(!hidden(observer,third),"two ordinary players see one another");
            holders.ofPlayer(target).set(b,0);holders.ofPlayer(third).set(b,7);
            check(hidden(observer,target)&&!hidden(target,observer)&&!hidden(third,target)&&!hidden(target,third),"four directions: observer exemption works even when the target binding is zero");
            holders.ofPlayer(observer).set(b,0);check(!hidden(observer,target),"viewer gains B and sees target without retrigger");
            holders.ofPlayer(observer).removeExplicit(b);holders.ofPlayer(target).removeExplicit(b);
            check(!hidden(observer,target),"target loses B and is restored");
            RealityMod.LOGGER.info("OBSERVER_PLAYER_HIDE_PASS");h.succeed();
        }finally{offline.run();players.forEach(p->p.discard());ExternalRuleService.start(server,root);}
    }
}

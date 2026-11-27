package com.reality.neoforge.creator.player;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.variable.VariableDomain;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.holder.RuleEffectSource;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

/** Disposable native-food/player fixtures. No user world or physical multiplayer clients are used. */
@GameTestHolder("reality_item_player_effects_qa") @PrefixGameTestTemplate(false)
public final class ItemPlayerEffectsGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(String board,boolean bag){
        var d=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"meal","name":"物品玩家效果 QA","nodes":[
          {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
          {"id":"eat","type":"function","ability":"eat","parentId":"root","enabled":true,"params":{"food":1,"useTicks":2,"alwaysEdible":true,"consumeItem":true}},
          {"id":"behavior","type":"effect","effect":"behavior","target":"actor","behaviorAction":"sprint","behaviorDecision":"deny","behaviorMode":"timed","behaviorTicks":40,"enabled":false},
          {"id":"glow","type":"effect","effect":"glow","target":"actor","color":"#ff3344","displayTicks":40,"enabled":true},
          {"id":"screen","type":"effect","effect":"screen","target":"actor","screenType":"vignette","screenMode":"timed","screenDuration":2},
          {"id":"armor","type":"effect","effect":"attribute","target":"actor","attribute":"armor","attributeMode":"add","value":2,"attributeDurationMode":"timed","duration":40},
          {"id":"buff","type":"effect","effect":"status","target":"actor","text":"minecraft:night_vision","duration":40,"value":1,"enabled":true}],
          "edges":[{"from":"root","to":"eat","port":"next","mount":true},{"from":"eat","to":"behavior","port":"next"},{"from":"eat","to":"glow","port":"next"},{"from":"eat","to":"screen","port":"next"},{"from":"eat","to":"armor","port":"next"},{"from":"eat","to":"buff","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();b.addProperty("id",board);
        if(bag){b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"bag\",\"type\":\"effect\",\"effect\":\"inventory\",\"target\":\"actor\",\"inventoryProfile\":\"qa:meal\"}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"eat\",\"to\":\"bag\",\"port\":\"next\"}"));}
        return d;
    }
    private static final class Fixture implements AutoCloseable {
        final GameTestHelper h;final ExternalEditorGameTests.Actor a,b;final Path data,isolated;final Runnable unregister;boolean closed;
        Fixture(GameTestHelper h)throws Exception{this.h=h;var server=h.getLevel().getServer();data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();isolated=data.resolve("item-player-effects-"+UUID.randomUUID());a=new ExternalEditorGameTests.Actor(h.getLevel());b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;unregister=ExternalEditorGameTests.onlineForTest(server,a,b);CreatorWorkbenchService.start(server,isolated);for(var p:List.of(a,b)){p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);p.setNoGravity(true);RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());}}
        ItemBlueprint publish(String board,boolean bag)throws Exception{var product=ExternalContentCompiler.compile(document(board,bag),board);CreatorWorkbenchService.publishExternalItem(a,product.item(),product.definitions());CreatorWorkbenchService.appliedContent(a,board,"item",product.name());CreatorWorkbenchService.setRuleEnabled(a.getServer(),"content:"+product.id(),true,-1);return product.item();}
        void use(ItemBlueprint item){a.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(item));check(a.getMainHandItem().use(h.getLevel(),a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"native food use starts");}
        public void close(){if(closed)return;closed=true;unregister.run();a.discard();b.discard();CreatorWorkbenchService.start(h.getLevel().getServer(),data);}
        void later(int tick,Checked step){h.runAfterDelay(tick,()->{try{step.run();}catch(Throwable e){close();throw new RuntimeException(e);}});}
    }
    @FunctionalInterface private interface Checked{void run()throws Exception;}
    @GameTest(template="empty",batch="item_player_effect_definitions",timeoutTicks=40)
    public static void deferred_display_and_behavior_variables_validate_without_event_target(GameTestHelper h){
        for(boolean display:List.of(true,false)){
            String board=UUID.randomUUID().toString();var doc=document(board,false);var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
            studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"qa:score\",\"domain\":\"player\",\"initial\":0}"));
            var nodes=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
            for(var value:nodes){var n=value.getAsJsonObject();
                if(display&&n.get("id").getAsString().equals("glow")){n.addProperty("effect","value");n.addProperty("ref","qa:score");}
                if(!display&&n.get("id").getAsString().equals("behavior")){
                    n.addProperty("behaviorAction","hurt_player");n.add("behaviorTargets",JsonParser.parseString("{\"whitelist\":{\"enabled\":true,\"conditions\":[{\"source\":\"target\",\"ref\":\"qa:score\",\"op\":\"has\",\"right\":\"number\",\"value\":0}]}}"));
                }
            }
            var product=ExternalContentCompiler.compile(doc,board);var item=product.item();
            com.reality.neoforge.creator.content.ContentDefinitionValidation.validateItem(item,id->product.definitions().stream().filter(d->d.id().equals(id)).findFirst());
            check(item.events().getFirst().references().stream().noneMatch(r->r.role()==StudioDataInput.Role.TARGET),"later display/interaction cannot require target at food time");
            try{com.reality.neoforge.creator.content.ContentDefinitionValidation.validateItem(item,id->Optional.empty());throw new GameTestAssertException("missing deferred variable accepted");}catch(IllegalArgumentException expected){}
            var wrong=new com.reality.core.variable.VariableDefinition(com.reality.core.id.VariableId.parse("qa:score"),"score",com.reality.core.variable.VariableType.INT,0,100,0,"",VariableDomain.WORLD,true,true);
            try{com.reality.neoforge.creator.content.ContentDefinitionValidation.validateItem(item,id->Optional.of(wrong));throw new GameTestAssertException("world variable used as player output");}catch(IllegalArgumentException expected){}
        }
        RealityMod.LOGGER.info("ITEM_PLAYER_EFFECTS_DEFINITION_PASS missing/wrong-scope deferred references rejected without adding an event target");h.succeed();
    }
    private static void grantBehavior(Fixture f,ItemBlueprint item){
        var context=new BlueprintContext(BlueprintItem.create(item),f.h.getLevel(),f.a,item.events().getFirst().references());
        PlayerBehaviorTimedEvents.plan(f.a,item.events().getFirst().evaluate(context).stream().filter(e->e.behaviorAction()!=null).toList(),CreatorWorkbenchService.contentSource(item.id())).apply();
    }
    @GameTest(template="empty",batch="item_player_effect_refresh",timeoutTicks=100)
    public static void repeated_grant_refreshes_and_other_item_source_survives_stop(GameTestHelper h)throws Exception{
        var f=new Fixture(h);try{
            var first=f.publish(UUID.randomUUID().toString(),false);var second=f.publish(UUID.randomUUID().toString(),false);
            grantBehavior(f,first);grantBehavior(f,second);
            CreatorWorkbenchService.setRuleEnabled(f.a.getServer(),"content:"+first.id(),false,-1);
            check(!PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"stopping one item keeps the other restriction");
            f.later(25,()->grantBehavior(f,second));
            f.later(48,()->{
                check(!PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"same item refreshes rather than keeping original expiry");
                check(PlayerBehaviorEvents.allows(f.b,CanvasPlayerBehavior.Action.SPRINT),"repeated grant never migrates to another player");
            });
            f.later(75,()->{
                check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"last active lease expires");
                grantBehavior(f,second);CreatorWorkbenchService.setRuleEnabled(f.a.getServer(),"content:"+second.id(),false,-1);
                check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"hot stop removes final item lease immediately");
                CreatorWorkbenchService.setRuleEnabled(f.a.getServer(),"content:"+second.id(),true,-1);
                check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"hot start does not replay old lease");
                RealityMod.LOGGER.info("ITEM_PLAYER_EFFECTS_REFRESH_PASS repeat expiry refresh, independent source stop, player isolation, immediate stop, no stale replay");f.close();h.succeed();
            });
        }catch(Throwable error){f.close();throw error;}
    }
    @GameTest(template="empty",batch="item_player_effect_food",timeoutTicks=120)
    public static void last_food_mixed_effects_safe_inventory_and_player_isolation(GameTestHelper h)throws Exception{
        var f=new Fixture(h);try{
            var board=UUID.randomUUID().toString();var item=f.publish(board,true);f.a.getInventory().setItem(9,new ItemStack(Items.DIAMOND,7));f.b.getInventory().setItem(9,new ItemStack(Items.GOLD_INGOT,5));f.a.inventoryMenu.setCarried(new ItemStack(Items.STONE));
            f.use(item);check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"starting consumption does not trigger completion effects");
            h.onEachTick(()->{if(!f.closed){if(f.a.isUsingItem())f.a.stepUse();f.a.stepNativeEffects();PlayerInventoryRules.update(f.a);}});
            f.later(8,()->{
                check(f.a.getMainHandItem().isEmpty(),"last item consumed exactly once");check(!PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"food granted timed sprint restriction despite legacy false flag");check(PlayerBehaviorEvents.allows(f.b,CanvasPlayerBehavior.Action.SPRINT),"other player is unrestricted");
                check(PlayerDisplayEvents.outputs(f.a).size()==1&&PlayerDisplayEvents.outputs(f.b).isEmpty(),"glow belongs only to eater");check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION)&&!f.b.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION),"native buff belongs only to eater");check(f.a.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).getBaseValue()==2,"native attribute committed alongside behavior/display/bag/media");
                check(PlayerInventoryBanks.active(f.a).equals(CanvasPlayerInventory.ORIGINAL)&&f.a.getInventory().getItem(9).getCount()==7,"cursor defers inventory without losing source items");
                f.a.inventoryMenu.setCarried(ItemStack.EMPTY);PlayerInventoryRules.update(f.a);check(PlayerInventoryBanks.active(f.a).equals("qa:meal")&&f.a.getInventory().isEmpty(),"empty new bank selected after safe consumption boundary");f.a.getInventory().setItem(10,new ItemStack(Items.EMERALD,3));
                CreatorWorkbenchService.start(f.a.getServer(),f.isolated);PlayerInventoryRules.update(f.a);check(PlayerInventoryBanks.active(f.a).equals("qa:meal")&&f.a.getInventory().getItem(10).getCount()==3,"event bank survives service restart");check(!PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT),"item lease survives restart without a held stack");
            });
            f.later(55,()->{
                check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT)&&PlayerDisplayEvents.outputs(f.a).isEmpty(),"timed behavior and glow expire");
                CreatorWorkbenchService.withdrawContent(f.a,board);PlayerInventoryRules.update(f.a);check(PlayerInventoryBanks.active(f.a).equals(CanvasPlayerInventory.ORIGINAL)&&f.a.getInventory().getItem(9).is(Items.DIAMOND)&&f.a.getInventory().getItem(9).getCount()==7,"withdraw restores original bank contents");check(f.a.getMainHandItem().isEmpty(),"withdraw cannot resurrect consumed meal");check(f.b.getInventory().getItem(9).is(Items.GOLD_INGOT)&&f.b.getInventory().getItem(9).getCount()==5,"other player inventory untouched");
                CreatorWorkbenchService.appliedContent(f.a,board,"item",item.name());CreatorWorkbenchService.setRuleEnabled(f.a.getServer(),"content:"+item.id(),true,-1);PlayerInventoryRules.update(f.a);check(PlayerInventoryBanks.active(f.a).equals(CanvasPlayerInventory.ORIGINAL),"reapply never revives stale event selection");
                RealityMod.LOGGER.info("ITEM_PLAYER_EFFECTS_NATIVE_PASS real last-food completion, mixed behavior/glow/buff/attribute/media/bank, two-player isolation, cursor boundary, restart, expiry, withdraw, no food duplication");f.close();h.succeed();
            });
        }catch(Throwable e){f.close();throw e;}
    }
    @GameTest(template="empty",batch="item_player_effect_transaction",timeoutTicks=40)
    public static void event_effects_rollback_conflict_and_stale_application(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var item=f.publish(UUID.randomUUID().toString(),true);var context=new BlueprintContext(BlueprintItem.create(item),h.getLevel(),f.a,item.events().getFirst().references());var effects=item.events().getFirst().evaluate(context);var source=CreatorWorkbenchService.contentSource(item.id());
            var engine=new CanvasEffectEngine();var holder=RealityMod.getInstance().getHolderBridge().ofPlayer(f.a);
            CanvasEffectEngine.Holders holders=new CanvasEffectEngine.Holders(){public com.reality.core.holder.VariableHolder resolve(StudioDataInput.Subject s){return s.domain()==VariableDomain.PLAYER&&s.role()!=StudioDataInput.Role.TARGET?holder:null;}public RuleEffectSource statusSource(){return source;}};
            var selected=effects.stream().filter(e->e.behaviorAction()!=null||e.displayAction()!=null||e.inventoryAction()!=null).toList();var writes=engine.planEffectsForSubjects(selected,holders,id->Optional.empty());
            check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT)&&PlayerInventoryEventSelection.decision(f.a)==null,"planning is read-only");engine.apply(writes);check(!PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT)&&PlayerInventoryEventSelection.decision(f.a)!=null,"event outputs committed");engine.restore(writes);check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT)&&PlayerDisplayEvents.outputs(f.a).isEmpty()&&PlayerInventoryEventSelection.decision(f.a)==null,"restore removes only transaction outputs");
            var oldPlan=engine.planEffectsForSubjects(selected,holders,id->Optional.empty());CreatorWorkbenchService.setRuleEnabled(f.a.getServer(),"content:"+item.id(),false,-1);try{engine.apply(oldPlan);throw new GameTestAssertException("stale application committed");}catch(IllegalStateException expected){}
            check(PlayerBehaviorEvents.allows(f.a,CanvasPlayerBehavior.Action.SPRINT)&&PlayerDisplayEvents.outputs(f.a).isEmpty()&&PlayerInventoryEventSelection.decision(f.a)==null,"stale source cannot leak any partial player effects");
            CreatorWorkbenchService.setRuleEnabled(f.a.getServer(),"content:"+item.id(),true,-1);
            var fresh=CreatorWorkbenchService.contentSource(item.id());var bag=effects.stream().filter(e->e.inventoryAction()!=null).findFirst().orElseThrow();var conflicting=bag.withInventoryAction(new com.reality.core.creator.player.CanvasPlayerInventoryAction(item.id(),"other",new CanvasPlayerInventory.Selection("qa:other",CanvasPlayerInventory.Death.VANILLA)));
            try{PlayerInventoryEventSelection.plan(f.a,List.of(bag,conflicting),fresh);throw new GameTestAssertException("conflicting inventory selections accepted");}catch(IllegalArgumentException expected){}
            RealityMod.LOGGER.info("ITEM_PLAYER_EFFECTS_TRANSACTION_PASS pure plans, commit/restore, stale application refusal, atomic output cleanup, inventory conflict");h.succeed();
        }
    }
    private ItemPlayerEffectsGameTests(){}
}

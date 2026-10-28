package com.reality.neoforge.creator.content;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemState;
import com.reality.core.creator.graph.CardGraph;
import com.reality.core.creator.graph.StudioCondition;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.mojang.authlib.GameProfile;
import com.google.gson.JsonObject;
import com.reality.core.creator.graph.CardGraph.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import com.reality.neoforge.creator.editor.CreatorRequest;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Isolated real-server test batch, excluded from the release. No access to the user's QA save. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class BlueprintItemGameTests {
    private static final class TestPlayer extends FakePlayer {
        private final boolean admin;
        TestPlayer(net.minecraft.server.level.ServerLevel level,boolean admin){super(level,new GameProfile(UUID.randomUUID(),"BlueprintQA"));this.admin=admin;setGameMode(GameType.SURVIVAL);}
        @Override public boolean hasPermissions(int level){return admin||level<=0;}
        void stepUse(){if(isUsingItem())updateUsingItem(getUseItem());}
        void forceFinish(){completeUsingItem();}
    }
    @GameTest(template="empty",batch="blueprint_workflow",timeoutTicks=80)
    public static void independent_edible_item_workflow(GameTestHelper h) throws Exception {
        var level=h.getLevel();var mod=RealityMod.getInstance();var bridge=mod.getHolderBridge();var manager=mod.getPlayerStateManager();
        var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();
        var testData=data.resolve("blueprint-gametest-"+UUID.randomUUID());
        var a=new TestPlayer(level,true);var b=new TestPlayer(level,true);var c=new TestPlayer(level,true);
        var interrupted=new TestPlayer(level,true);var early=new TestPlayer(level,true);var changed=new TestPlayer(level,true);var denied=new TestPlayer(level,false);
        var players=List.of(a,b,c,interrupted,early,changed,denied);
        for(var p:players){manager.getPlayerStateService().getOrCreate(p.getUUID());p.getFoodData().setFoodLevel(10);p.getFoodData().setSaturation(2);}
        var food=blueprint("可食泥土","minecraft:dirt",true,false);
        var retained=blueprint("金苹果外观","minecraft:enchanted_golden_apple",false,true);
        var mutate=blueprint("中途改配置","minecraft:apple",true,false);
        var plain=ItemBlueprint.create();
        var pv=definition("player",VariableDomain.PLAYER);var wv=definition("world",VariableDomain.WORLD);var iv=definition("item",VariableDomain.ITEM);
        for(var d:List.of(pv,wv,iv))manager.saveDefinition(d);
        bridge.ofPlayer(b).set(pv.id(),10);bridge.ofLevel(level).set(wv.id(),10);
        var trigger=node(Kind.TRIGGER,Subject.PLAYER,"");var pe=node(Kind.ADD,Subject.PLAYER,pv.id().toString());
        var we=node(Kind.ADD,Subject.WORLD,wv.id().toString());var ie=node(Kind.ADD,Subject.ITEM,iv.id().toString());
        var graph=new CardGraph(UUID.randomUUID(),"吃完修改三个来源",EventType.ON_EAT_COMPLETE,retained.eventKey(),true,List.of(trigger,pe,we,ie),List.of(new Edge(trigger.id(),pe.id()),new Edge(trigger.id(),we.id()),new Edge(trigger.id(),ie.id())));
        new CreatorWorkspaceStore(testData).replace(0,List.of(graph),Set.of(),manager.getVariableRegistry()::find);
        CreatorWorkbenchService.start(level.getServer(),testData);
        Runnable cleanup=()->{CreatorWorkbenchService.start(level.getServer(),data);players.forEach(p->{BlueprintItem.clear(p);p.discard();});};
        try {
            save(denied,food,null);check(CreatorWorkbenchService.findItem(level.getServer(),food.id()).isEmpty(),"non-admin save rejected");
            for(var d:List.of(food,retained,mutate,plain))save(a,d,null);
            check(new ItemBlueprintStore(testData).find(food.id()).orElseThrow().equals(food),"definition persisted");
            CreatorWorkbenchService.start(level.getServer(),testData);
            check(CreatorWorkbenchService.findItem(level.getServer(),food.id()).orElseThrow().equals(food),"definition survives service reload");
            var effectBase=CardGraph.create();
            var owned=new CardGraph(effectBase.id(),"此物品的使用效果",EventType.ON_EAT_COMPLETE,food.eventKey(),false,effectBase.nodes(),effectBase.edges());
            var catalogBefore=new CreatorWorkspaceStore(testData).catalog();
            saveGraph(denied,owned,catalogBefore.revision());
            check(new CreatorWorkspaceStore(testData).catalog().equals(catalogBefore),"non-admin effect save rejected without changing catalog");
            saveGraph(a,owned,catalogBefore.revision());
            var savedEffects=new CreatorWorkspaceStore(testData).catalog();
            check(savedEffects.graphs().contains(owned)&&savedEffects.revision()==catalogBefore.revision()+1,"actual save handler persists item-owned effect");
            var changedEvent=owned.withTrigger(EventType.ON_USE_COMPLETE);
            saveGraph(a,changedEvent,savedEffects.revision());
            var changedEffects=new CreatorWorkspaceStore(testData).catalog();
            check(changedEffects.graphs().contains(changedEvent)&&changedEffects.revision()==savedEffects.revision()+1,"actual save handler preserves item ownership when event changes");
            for(String invalidOwner:List.of("*",retained.eventKey())) {
                var moved=new CardGraph(owned.id(),owned.name(),changedEvent.trigger(),invalidOwner,false,owned.nodes(),owned.edges());
                saveGraph(a,moved,changedEffects.revision());
                check(new CreatorWorkspaceStore(testData).catalog().equals(changedEffects),"actual save handler rejects moving an item effect to another item or all items");
            }
            var missingOwner=new CardGraph(UUID.randomUUID(),owned.name(),owned.trigger(),ItemBlueprint.create().eventKey(),false,owned.nodes(),owned.edges());
            saveGraph(a,missingOwner,changedEffects.revision());
            check(new CreatorWorkspaceStore(testData).catalog().equals(changedEffects),"actual save handler rejects effect for a missing item without changing catalog");
            CreatorWorkbenchService.start(level.getServer(),testData);
            var give=giveRequest(food);CreatorWorkbenchService.executeRequest(denied,give);check(denied.getInventory().isEmpty(),"non-admin give rejected");
            CreatorWorkbenchService.executeRequest(a,give);CreatorWorkbenchService.executeRequest(a,give);
            check(count(a)==1,"replayed give creates exactly one item");
            CreatorWorkbenchService.executeRequest(a,giveRequest(food));check(count(a)==2&&a.getInventory().getItem(0).getCount()==2&&a.getInventory().getItem(1).isEmpty(),"repeated give merges same definition into one stack");
            check(bridge.ofItemStack(a.getMainHandItem())==null,"read-only holder lookup never makes a plain stack individual");
            var assign=new JsonObject();assign.addProperty("variable",iv.id().toString());
            CreatorWorkbenchService.executeRequest(a,new CreatorRequest(UUID.randomUUID(),CreatorRequest.Operation.ASSIGN,0,assign.toString()));
            var first=a.getInventory().getItem(0);var second=a.getInventory().getItem(1);
            check(first.getCount()==1&&second.getCount()==1&&first.getMaxStackSize()==1&&second.getMaxStackSize()==64,"explicit assignment isolates one piece and preserves ordinary remainder");
            BlueprintStacks.makeIndividual(second);
            check(!bridge.ofItemStack(first).holderId().equals(bridge.ofItemStack(second).holderId()),"fresh instance identity");
            bridge.ofItemStack(first).set(iv.id(),7);check(!bridge.ofItemStack(second).has(iv.id()),"instance values independent");
            var encoded=first.save(level.registryAccess());
            check(bridge.ofItemStack(ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)encoded)).get(iv.id())==7,"custom identity and variables survive item serialization");
            for(int i=2;i<36;i++)a.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            CreatorWorkbenchService.executeRequest(a,giveRequest(food));check(count(a)==2&&a.getInventory().getItem(35).getCount()==64,"full inventory neither overwrites nor drops");
            a.getInventory().clearContent();
            var vanilla=new ItemStack(Items.DIRT);a.setItemInHand(InteractionHand.MAIN_HAND,vanilla);
            vanilla.use(level,a,InteractionHand.MAIN_HAND);check(!a.isUsingItem(),"ordinary dirt remains non-edible");
            a.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(plain));a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);check(!a.isUsingItem(),"no capability means no food use");
            a.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(food));a.getFoodData().setFoodLevel(20);a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);check(!a.isUsingItem(),"full hunger rejects normal food");a.getFoodData().setFoodLevel(10);
            start(a,food);a.getMainHandItem().setCount(3);
            start(b,retained);BlueprintStacks.makeIndividual(b.getMainHandItem());bridge.ofItemStack(b.getMainHandItem()).set(iv.id(),10);
            c.setGameMode(GameType.CREATIVE);start(c,food);start(interrupted,food);start(early,food);start(changed,mutate);
            early.forceFinish();check(early.getFoodData().getFoodLevel()==10&&early.getMainHandItem().getCount()==1,"early completion has no settlement");
            var revised=new ItemBlueprint(mutate.id(),"修改后",mutate.appearance(),"",mutate.capabilities());save(a,revised,mutate);
            check(CreatorWorkbenchService.findItem(level.getServer(),mutate.id()).orElseThrow().equals(revised),"save changes same blueprint");
            save(a,mutate,mutate);check(CreatorWorkbenchService.findItem(level.getServer(),mutate.id()).orElseThrow().equals(revised),"stale save cannot overwrite");
            for(int tick=1;tick<=4;tick++) {
                final int step=tick;
                h.runAfterDelay(tick,()->{
                    try {
                        for(var p:List.of(a,b,c,interrupted,changed))p.stepUse();
                        if(step==1)interrupted.releaseUsingItem();
                        if(step==4){
                            check(a.getMainHandItem().getCount()==2&&a.getFoodData().getFoodLevel()==14,"completed food consumes one, not the entire stack");
                            check(ItemStack.isSameItemSameComponents(a.getMainHandItem(),BlueprintItem.create(food)),"remaining food still stacks after completion events");
                            check(a.getFoodData().getSaturationLevel()==5,"saturation uses direct amount");
                            check(b.getMainHandItem().getCount()==1&&b.getFoodData().getFoodLevel()==14&&b.getActiveEffects().isEmpty(),"golden apple appearance has only configured food and no potion effects");
                            check(c.getMainHandItem().getCount()==1&&c.getFoodData().getFoodLevel()==14,"creative retains item");
                            check(interrupted.getFoodData().getFoodLevel()==10&&interrupted.getMainHandItem().getCount()==1,"interruption has no effects");
                            check(!changed.isUsingItem()&&changed.getFoodData().getFoodLevel()==10&&changed.getMainHandItem().getCount()==1,"mid-use definition change cancels without loss");
                            check(bridge.ofPlayer(b).get(pv.id())==9&&bridge.ofLevel(level).get(wv.id())==9&&bridge.ofItemStack(b.getMainHandItem()).get(iv.id())==9,"logical identity event writes player/world/actual retained instance exactly once");
                            b.forceFinish();check(b.getFoodData().getFoodLevel()==14&&bridge.ofItemStack(b.getMainHandItem()).get(iv.id())==9,"duplicate finish cannot reapply effects");
                            var forged=new net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Finish(b,b.getMainHandItem().copy(),0,b.getMainHandItem());
                            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(forged);check(bridge.ofItemStack(b.getMainHandItem()).get(iv.id())==9,"unaccepted completion event cannot run graphs");
                            b.getFoodData().setFoodLevel(20);b.getMainHandItem().use(level,b,InteractionHand.MAIN_HAND);check(b.isUsingItem(),"always-edible permits full hunger");b.releaseUsingItem();
                            var negative=new ItemBlueprint(food.id(),food.name(),food.appearance(),food.description(),new ItemBlueprint.Capabilities(new ItemBlueprint.Food(-100,-100,4,true,false)));
                            save(a,negative,food);check(CreatorWorkbenchService.findItem(level.getServer(),food.id()).orElseThrow().equals(negative),"negative food amounts accepted by actual save handler");
                            check(BlueprintItem.definition(c.getMainHandItem(),level).orElseThrow().equals(negative),"existing instance sees updated definition without re-give");
                            RealityMod.LOGGER.info("BLUEPRINT_WORKFLOW_PASS: item-effect save and ownership protection, independent identity, persistence, permission, replay, full inventory, real timed consumption, interrupt, early/duplicate rejection, creative, carrier isolation, multi-holder effects, live definition updates");
                            cleanup.run();h.succeed();
                        }
                    }catch(Throwable e){cleanup.run();throw e;}
                });
            }
        }catch(Throwable e){cleanup.run();throw e;}
    }
    @GameTest(template="empty",batch="stack_safety",timeoutTicks=40)
    public static void stack_merge_migration_and_individual_safety(GameTestHelper h) {
        var p=new TestPlayer(h.getLevel(),true);var item=blueprint("堆叠测试","minecraft:dirt",true,false);
        try {
            var first=BlueprintItem.create(item);var second=BlueprintItem.create(item);
            check(first.getMaxStackSize()==64&&ItemStack.isSameItemSameComponents(first,second),"same blueprint produces identical stack components");
            p.getInventory().add(first);p.getInventory().add(second);
            check(p.getMainHandItem().getCount()==2,"native Minecraft inventory merges new items");
            var split=p.getMainHandItem().split(1);p.getInventory().add(split);check(p.getMainHandItem().getCount()==2,"native split then merge preserves count");
            var other=blueprint(item.name(),item.appearance(),true,false);
            check(!ItemStack.isSameItemSameComponents(BlueprintItem.create(item),BlueprintItem.create(other)),"separately authored definitions are not auto-merged by equal properties");
            var old=BlueprintItem.create(item);
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,old,t->t.putString("reality:holder_id",UUID.randomUUID().toString()));
            old.set(net.minecraft.core.component.DataComponents.MAX_STACK_SIZE,1);BlueprintStacks.normalize(old);
            check(ItemStack.isSameItemSameComponents(old,BlueprintItem.create(item)),"old string UUID and forced stack limit safely normalized");
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,old,t->t.putUUID("reality:holder_id",UUID.randomUUID()));BlueprintStacks.normalize(old);
            check(ItemStack.isSameItemSameComponents(old,BlueprintItem.create(item)),"old NBT UUID normalized too");
            var stateful=BlueprintItem.create(item);
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,stateful,t->{var v=new net.minecraft.nbt.CompoundTag();v.putDouble("test:charge",7);t.put("reality:variables",v);});
            var before=stateful.copy();BlueprintStacks.normalize(stateful);
            check(stateful.getMaxStackSize()==1&&ItemStack.isSameItemSameComponents(before,stateful),"legacy per-piece values are preserved and never merged");
            var restored=ItemStack.parseOptional(h.getLevel().registryAccess(),(net.minecraft.nbt.CompoundTag)stateful.save(h.getLevel().registryAccess()));
            BlueprintStacks.normalize(restored);
            check(restored.getMaxStackSize()==1&&ItemStack.matches(before,restored),"legacy per-piece values survive save/reload after shared stack-size change");
            var renamed=BlueprintItem.create(item);renamed.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("个人命名"));
            check(!ItemStack.isSameItemSameComponents(renamed,BlueprintItem.create(item)),"custom names are not stripped for merging");
            var enchanted=BlueprintItem.create(item);net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,enchanted,t->t.putString("another_mod:data","keep"));
            BlueprintStacks.normalize(enchanted);check(enchanted.getMaxStackSize()==1,"foreign custom state is conservatively kept individual");
            for(int i=1;i<36;i++)p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            check(BlueprintStacks.giveOne(p,BlueprintItem.create(item))&&p.getMainHandItem().getCount()==3,"full inventory can still merge into nonfull stack");
            var fullBefore=p.getMainHandItem().copy();boolean rejected=false;
            try{BlueprintStacks.prepareHeldIndividual(p);}catch(IllegalArgumentException e){rejected=true;}
            check(rejected&&ItemStack.matches(fullBefore,p.getMainHandItem()),"full inventory blocks per-piece split without modifying the stack");
            p.getMainHandItem().setCount(64);check(!BlueprintStacks.giveOne(p,BlueprintItem.create(item))&&p.getMainHandItem().getCount()==64,"full inventory and full stack refuse without loss");
            p.getInventory().setItem(1,ItemStack.EMPTY);var independent=BlueprintStacks.prepareHeldIndividual(p);
            check(independent.getCount()==1&&independent.getMaxStackSize()==1&&p.getInventory().getItem(1).getCount()==63,"explicit isolation preserves all sixty-four pieces");
            check(!ItemStack.isSameItemSameComponents(independent,p.getInventory().getItem(1)),"independent state cannot merge back into shared stack");
            RealityMod.LOGGER.info("BLUEPRINT_STACK_PASS: native merge/split, same-template identity, legacy normalization, state preservation, full inventory, single-piece editing");
            h.succeed();
        }finally{p.discard();}
    }
    private static ItemBlueprint blueprint(String name,String model,boolean consume,boolean always){return new ItemBlueprint(UUID.randomUUID(),name,model,"",new ItemBlueprint.Capabilities(new ItemBlueprint.Food(4,3,4,always,consume)));}
    @GameTest(template="empty",batch="studio_states",timeoutTicks=80)
    public static void conditional_states_real_use_and_independent_initial_values(GameTestHelper h)throws Exception{
        var level=h.getLevel();var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();var bridge=mod.getHolderBridge();
        var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();var testData=data.resolve("studio-state-test-"+UUID.randomUUID());
        var a=new TestPlayer(level,true);var b=new TestPlayer(level,true);
        for(var p:List.of(a,b)){manager.getPlayerStateService().getOrCreate(p.getUUID());p.getFoodData().setFoodLevel(10);p.getFoodData().setSaturation(0);}
        var playerValue=definition("state_player",VariableDomain.PLAYER);var worldValue=definition("state_world",VariableDomain.WORLD);var itemValue=definition("state_item",VariableDomain.ITEM);
        for(var d:List.of(playerValue,worldValue,itemValue))manager.saveDefinition(d);
        bridge.ofPlayer(a).set(playerValue.id(),5);bridge.ofPlayer(b).set(playerValue.id(),15);bridge.ofLevel(level).set(worldValue.id(),10);
        var condition=StudioCondition.group(StudioCondition.Kind.ALL,List.of(
                StudioCondition.compare(StudioDataInput.variable(VariableDomain.PLAYER,playerValue.id().toString()),ComparisonOperator.LESS_THAN,StudioDataInput.variable(VariableDomain.WORLD,worldValue.id().toString())),
                StudioCondition.compare(StudioDataInput.variable(VariableDomain.ITEM,itemValue.id().toString()),ComparisonOperator.GREATER_THAN,StudioDataInput.constant(0))));
        var state=new ItemState(UUID.randomUUID(),"可使用状态",true,condition,"minecraft:apple","按观察者改名","按观察者说明",ItemState.FoodMode.OVERRIDE,new ItemBlueprint.Food(3,1,4,true,false));
        var item=new ItemBlueprint(UUID.randomUUID(),"默认不可食","minecraft:dirt","",ItemBlueprint.Capabilities.empty(),List.of(state),Map.of(itemValue.id().toString(),7d));
        var startRule=completionScopeRule(item,state.id().toString(),worldValue.id().toString(),21);
        var laterRule=completionScopeRule(item,"default",worldValue.id().toString(),22);
        new CreatorWorkspaceStore(testData).replace(0,List.of(startRule,laterRule),Set.of(),manager.getVariableRegistry()::find);
        CreatorWorkbenchService.start(level.getServer(),testData);
        Runnable cleanup=()->{CreatorWorkbenchService.start(level.getServer(),data);for(var p:List.of(a,b)){BlueprintItem.clear(p);p.discard();}};
        try{
            save(a,item,null);check(CreatorWorkbenchService.findItem(level.getServer(),item.id()).orElseThrow().equals(item),"states saved through real request handler");
            var first=BlueprintItem.create(item);var second=BlueprintItem.create(item);var before=first.copy();
            var ac=new com.reality.neoforge.item.blueprint.BlueprintContext(first,level,a);var bc=new com.reality.neoforge.item.blueprint.BlueprintContext(first,level,b);
            check(item.resolve(ac).stateId().equals(state.id())&&item.resolve(bc).stateId()==null,"one physical stack resolves different states for two players");
            check(ItemStack.matches(before,first),"resolution never mutates item components");
            check(first.getMaxStackSize()==1&&bridge.ofItemStack(first).get(itemValue.id())==7,"initial values applied only on new individual item");
            check(!bridge.ofItemStack(first).holderId().equals(bridge.ofItemStack(second).holderId()),"new pieces have independent identities");
            bridge.ofItemStack(second).set(itemValue.id(),2);check(bridge.ofItemStack(first).get(itemValue.id())==7,"second instance does not share progress");
            var revised=new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),item.states(),Map.of(itemValue.id().toString(),99d));save(a,revised,item);
            check(bridge.ofItemStack(first).get(itemValue.id())==7&&bridge.ofItemStack(BlueprintItem.create(revised)).get(itemValue.id())==99,"template initial-value edit affects new pieces only");
            a.setItemInHand(InteractionHand.MAIN_HAND,first);b.setItemInHand(InteractionHand.MAIN_HAND,second);
            first.use(level,a,InteractionHand.MAIN_HAND);second.use(level,b,InteractionHand.MAIN_HAND);
            check(a.isUsingItem()&&!b.isUsingItem(),"server capability follows actual actor, not the displayed carrier");
            bridge.ofPlayer(a).set(playerValue.id(),50);
            check(revised.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(first,level,a)).stateId()==null,"condition re-evaluates after value change");
            for(int i=1;i<=4;i++){int step=i;h.runAfterDelay(i,()->{try{
                a.stepUse();if(step==4){
                    check(a.getFoodData().getFoodLevel()==13&&first.getCount()==1,"in-progress use retains accepted start-state parameters");
                    check(bridge.ofLevel(level).get(worldValue.id())==21,"real finish event fires original A state rule, not newly resolved default B rule");
                    var dropped=new net.minecraft.world.entity.item.ItemEntity(level,0,100,0,first.copy());
                    var encoded=dropped.getItem().save(level.registryAccess());var restored=ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)encoded);
                    check(BlueprintItem.id(restored).orElseThrow().equals(item.id())&&bridge.ofItemStack(restored).get(itemValue.id())==7,"drop/serialize retains blueprint and independent values");
                    CreatorWorkbenchService.start(level.getServer(),testData);check(CreatorWorkbenchService.findItem(level.getServer(),item.id()).orElseThrow().equals(revised),"states persist over service restart");
                    RealityMod.LOGGER.info("STUDIO_STATES_PASS: multi-source states, two actors, start-state settlement, independent initial values, template edits, drop serialization, persistence");cleanup.run();h.succeed();
                }
            }catch(Throwable e){cleanup.run();throw e;}});}
        }catch(Throwable e){cleanup.run();throw e;}
    }
    private static CardGraph completionScopeRule(ItemBlueprint item,String state,String variable,double value){
        var trigger=CardGraph.create().nodes().getFirst();
        var effect=new Node(UUID.randomUUID(),Kind.SET,Subject.WORLD,variable,ComparisonOperator.LESS_THAN,value,0,0);
        return new CardGraph(UUID.randomUUID(),"完成时的来源形态",com.reality.core.event.EventType.ON_EAT_COMPLETE,item.eventKey(),true,List.of(trigger,effect),List.of(new Edge(trigger.id(),effect.id()))).withItemStateScope(state);
    }
    @GameTest(template="empty",batch="studio_ticks",timeoutTicks=80)
    public static void tick_adapters_locations_dedup_and_computed_outputs(GameTestHelper h)throws Exception{
        var level=h.getLevel();var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();var bridge=mod.getHolderBridge();
        var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();var testData=data.resolve("studio-tick-test-"+UUID.randomUUID());var p=new TestPlayer(level,true);
        manager.getPlayerStateService().getOrCreate(p.getUUID());
        var pv=definition("tick_player",VariableDomain.PLAYER);var iv=definition("tick_item",VariableDomain.ITEM);var wv=definition("tick_world",VariableDomain.WORLD);
        for(var d:List.of(pv,iv,wv))manager.saveDefinition(d);bridge.ofPlayer(p).set(pv.id(),0);bridge.ofLevel(level).set(wv.id(),3);
        var base=ItemBlueprint.create();var item=new ItemBlueprint(base.id(),"周期测试",base.appearance(),"",base.capabilities(),List.of(),Map.of(iv.id().toString(),10d));
        var t=node(Kind.TRIGGER,Subject.PLAYER,"");var output=new Node(UUID.randomUUID(),Kind.ADD,Subject.ITEM,iv.id().toString(),ComparisonOperator.EQUAL,0,0,0,null,StudioDataInput.calculate(StudioDataInput.Kind.MULTIPLY,StudioDataInput.variable(VariableDomain.WORLD,wv.id().toString()),StudioDataInput.constant(2)));
        var g=new CardGraph(UUID.randomUUID(),"主手每 tick",EventType.INTERVAL,item.eventKey(),true,List.of(t,output),List.of(new Edge(t.id(),output.id())),new TickSchedule(1,TickLocation.MAIN_HAND));
        var ground=new CardGraph(UUID.randomUUID(),"地面每 tick",EventType.INTERVAL,item.eventKey(),true,g.nodes(),g.edges(),new TickSchedule(1,TickLocation.GROUND));
        var failed=node(Kind.ADD,Subject.PLAYER,pv.id().toString());
        var atomic=new CardGraph(UUID.randomUUID(),"地面没有玩家不能半执行",EventType.INTERVAL,item.eventKey(),true,List.of(t,output,failed),List.of(new Edge(t.id(),output.id()),new Edge(output.id(),failed.id())),new TickSchedule(1,TickLocation.GROUND));
        new CreatorWorkspaceStore(testData).replace(0,List.of(g,ground,atomic),Set.of(),manager.getVariableRegistry()::find);CreatorWorkbenchService.start(level.getServer(),testData);
        try{
            save(p,item,null);var stack=BlueprintItem.create(item);p.setItemInHand(InteractionHand.MAIN_HAND,stack);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
            check(bridge.ofItemStack(stack).get(iv.id())==16,"actual player tick adapter updates once in selected location");
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
            check(bridge.ofItemStack(stack).get(iv.id())==16,"duplicate same-tick delivery does not reapply");
            var other=BlueprintItem.create(item);p.getInventory().setItem(2,other);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));check(bridge.ofItemStack(other).get(iv.id())==10,"main-hand scope never updates other inventory slots");
            var dropped=new net.minecraft.world.entity.item.ItemEntity(level,0,100,0,BlueprintItem.create(item));
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(dropped));
            check(bridge.ofItemStack(dropped.getItem()).get(iv.id())==16,"actual ground tick runs once and missing-player graph is atomic");
            check(bridge.ofPlayer(p).get(pv.id())==0,"ground does not invent a nearby player");
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(dropped));check(bridge.ofItemStack(dropped.getItem()).get(iv.id())==16,"ground tick deduplicated");
            RealityMod.LOGGER.info("STUDIO_TICK_PASS: real player/entity adapters, scoped execution, computed multi-source output, dedup, missing-target atomic rejection");h.succeed();
        }finally{CreatorWorkbenchService.start(level.getServer(),data);p.discard();}
    }
    private static void start(TestPlayer p,ItemBlueprint d){p.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(d));p.getMainHandItem().use(p.level(),p,InteractionHand.MAIN_HAND);check(p.isUsingItem(),"food starts");}
    private static void save(TestPlayer player,ItemBlueprint d,ItemBlueprint before){var body=new JsonObject();body.add("item",CreatorWorkbenchService.JSON.toJsonTree(d));body.add("previous",CreatorWorkbenchService.JSON.toJsonTree(before));CreatorWorkbenchService.executeRequest(player,new CreatorRequest(UUID.randomUUID(),CreatorRequest.Operation.SAVE_ITEM,0,body.toString()));}
    private static void saveGraph(TestPlayer player,CardGraph graph,long revision){var body=new JsonObject();body.addProperty("graphId",graph.id().toString());body.add("graph",CreatorWorkbenchService.JSON.toJsonTree(graph));CreatorWorkbenchService.executeRequest(player,new CreatorRequest(UUID.randomUUID(),CreatorRequest.Operation.SAVE_GRAPH,revision,body.toString()));}
    private static CreatorRequest giveRequest(ItemBlueprint d){var body=new JsonObject();body.addProperty("itemId",d.id().toString());body.add("expected",CreatorWorkbenchService.JSON.toJsonTree(d));return new CreatorRequest(UUID.randomUUID(),CreatorRequest.Operation.GIVE_ITEM,0,body.toString());}
    private static int count(TestPlayer player){return player.getInventory().items.stream().filter(s->s.getItem() instanceof BlueprintItem).mapToInt(ItemStack::getCount).sum();}
    private static VariableDefinition definition(String name,VariableDomain domain){return new VariableDefinition(VariableId.parse("blueprint_test:"+name),name,VariableType.FLOAT,0,0,0,"",domain,false,false);}
    private static Node node(Kind kind,Subject subject,String variable){return new Node(UUID.randomUUID(),kind,subject,variable,ComparisonOperator.GREATER_THAN,-1,0,0);}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}

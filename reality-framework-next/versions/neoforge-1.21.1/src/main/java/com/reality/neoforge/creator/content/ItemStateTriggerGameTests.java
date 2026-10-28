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
import com.reality.core.event.*;
import com.reality.core.variable.*;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ItemStateTriggerGameTests {
    @GameTest(template="empty",batch="item_state_trigger_scope",timeoutTicks=80)
    public static void state_scope_freezes_source_and_does_not_touch_other_stack(GameTestHelper h)throws Exception {
        var level=h.getLevel();var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();var bridge=mod.getHolderBridge();
        var original=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();
        var data=original.resolve("state-trigger-test-"+UUID.randomUUID());
        var actor=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"StateScope"));
        manager.getPlayerStateService().getOrCreate(actor.getUUID());
        var energy=new VariableDefinition(VariableId.parse("state_trigger:energy"),"能量",VariableType.FLOAT,0,100,10,"",VariableDomain.ITEM,false,false);
        manager.saveDefinition(energy);
        var state=new ItemState(UUID.randomUUID(),"A",true,StudioCondition.compare(StudioDataInput.variable(VariableDomain.ITEM,energy.id().toString()),ComparisonOperator.GREATER_THAN,StudioDataInput.constant(5)),null,null,null,ItemState.FoodMode.INHERIT,null);
        var item=new ItemBlueprint(UUID.randomUUID(),"两种形态","minecraft:dirt","",ItemBlueprint.Capabilities.empty(),List.of(state),Map.of(energy.id().toString(),10d));
        new ItemBlueprintStore(data).save(item,null,ignored->{});
        var a=graph(item,state.id().toString(),energy.id().toString(),0);
        var b=graph(item,"default",energy.id().toString(),3);
        new CreatorWorkspaceStore(data).replace(0,List.of(a,b),Set.of(),manager.getVariableRegistry()::find);
        CreatorWorkbenchService.start(level.getServer(),data);
        try {
            var first=BlueprintItem.create(item);var second=BlueprintItem.create(item);
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,first);
            actor.getInventory().setItem(5,second);
            var firstInputs=new BlueprintContext(first,level,actor);
            check(state.id().toString().equals(firstInputs.eventState()),"source starts in A");
            fire(actor,first,firstInputs,item.eventKey(),bridge);
            check(bridge.ofItemStack(first).get(energy.id())==0,"A effect changes form but B must not execute in same event");
            check(bridge.ofItemStack(second).get(energy.id())==10,"other A in inventory untouched");
            var nextInputs=new BlueprintContext(first,level,actor);
            check("default".equals(nextInputs.eventState()),"next real event sees B");
            fire(actor,first,nextInputs,item.eventKey(),bridge);
            check(bridge.ofItemStack(first).get(energy.id())==3,"B executes on next event without running A");
            check(bridge.ofItemStack(second).get(energy.id())==10,"second piece still unchanged");
            check(new CreatorWorkspaceStore(data).catalog().graphs().getFirst().itemStateScope().orElseThrow().equals(state.id().toString()),"scope survives disk reload");
            RealityMod.LOGGER.info("ITEM_STATE_TRIGGER_PASS: A/B source isolation, same-event snapshot, next-event transition, other stack unchanged, persistence");
            h.succeed();
        } finally {CreatorWorkbenchService.start(level.getServer(),original);actor.discard();}
    }
    private static void fire(FakePlayer actor,net.minecraft.world.item.ItemStack stack,BlueprintContext inputs,String event,com.reality.neoforge.holder.NeoForgeHolderBridge bridge){
        CreatorWorkbenchService.event(EventContext.builder(EventType.ON_USE_COMPLETE,event).withExecutor(bridge.ofPlayer(actor)).withHeldItem(bridge.ofItemStack(stack)).withWorld(bridge.ofLevel(actor.level())).withAttribute("studio_inputs",inputs).build());
    }
    private static CardGraph graph(ItemBlueprint item,String state,String variable,double value){
        var base=CardGraph.create();var trigger=base.nodes().getFirst();
        var effect=new CardGraph.Node(UUID.randomUUID(),CardGraph.Kind.SET,CardGraph.Subject.ITEM,variable,ComparisonOperator.LESS_THAN,value,0,0);
        return new CardGraph(UUID.randomUUID(),"状态限定 "+state,EventType.ON_USE_COMPLETE,item.eventKey(),true,List.of(trigger,effect),List.of(new CardGraph.Edge(trigger.id(),effect.id()))).withItemStateScope(state);
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}

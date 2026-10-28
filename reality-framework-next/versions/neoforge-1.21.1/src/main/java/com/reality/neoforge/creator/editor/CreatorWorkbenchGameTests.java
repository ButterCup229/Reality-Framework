package com.reality.neoforge.creator.editor;

import com.mojang.authlib.GameProfile;
import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.core.creator.graph.CardGraph;
import com.reality.core.creator.graph.CardGraph.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Development-only server integration test. Never ships in the distribution JAR. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class CreatorWorkbenchGameTests {
    @GameTest(template="empty",timeoutTicks=100)
    public static void scoped_cards_on_real_damage_and_conditional_grant(GameTestHelper h) throws Exception {
        var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();var bridge=mod.getHolderBridge();
        var level=h.getLevel();var data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();
        var a=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"CardsTest"));
        var b=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"GrantTest"));
        manager.getPlayerStateService().getOrCreate(a.getUUID());manager.getPlayerStateService().getOrCreate(b.getUUID());
        var player=definition("player",VariableDomain.PLAYER,10);var world=definition("world",VariableDomain.WORLD,7);var item=definition("item",VariableDomain.ITEM,3);var auto=definition("auto",VariableDomain.PLAYER,42);
        for(var d:List.of(player,world,item,auto))manager.saveDefinition(d);
        var sword=new ItemStack(Items.DIAMOND_SWORD);a.setItemInHand(InteractionHand.MAIN_HAND,sword);
        bridge.ofItemStack(sword).set(item.id(),3);bridge.ofLevel(level).set(world.id(),7);
        var trigger=node(Kind.TRIGGER,Subject.PLAYER,"",0);var wc=node(Kind.COMPARE,Subject.WORLD,world.id().toString(),5);var ic=node(Kind.COMPARE,Subject.ITEM,item.id().toString(),2);var all=node(Kind.ALL,Subject.PLAYER,"",0);
        var give=node(Kind.GRANT,Subject.PLAYER,player.id().toString(),0);var pa=node(Kind.ADD,Subject.PLAYER,player.id().toString(),-1);var wa=node(Kind.ADD,Subject.WORLD,world.id().toString(),-1);var ia=node(Kind.ADD,Subject.ITEM,item.id().toString(),-1);
        var damage=new CardGraph(UUID.randomUUID(),"真实伤害多来源",EventType.ON_DAMAGE,"minecraft:cow",true,List.of(trigger,wc,ic,all,give,pa,wa,ia),List.of(new Edge(trigger.id(),wc.id()),new Edge(trigger.id(),ic.id()),new Edge(wc.id(),all.id()),new Edge(ic.id(),all.id()),new Edge(all.id(),give.id()),new Edge(give.id(),pa.id()),new Edge(give.id(),wa.id()),new Edge(give.id(),ia.id())));
        var join=new CardGraph(UUID.randomUUID(),"入服按世界条件给予",EventType.PLAYER_JOIN,"*",true,List.of(trigger,wc,give),List.of(new Edge(trigger.id(),wc.id()),new Edge(wc.id(),give.id())));
        var testData=data.resolve("creator-gametest-only");var store=new CreatorWorkspaceStore(testData);
        store.replace(store.catalog().revision(),List.of(damage,join),Set.of(auto.id().toString()),manager.getVariableRegistry()::find);
        CreatorWorkbenchService.start(level.getServer(),testData);
        try {
            var cow=h.spawn(EntityType.COW,new net.minecraft.core.BlockPos(3,1,3));
            check(cow.hurt(cow.damageSources().playerAttack(a),1),"native damage accepted");
            check(bridge.ofPlayer(a).get(player.id())==9,"conditional grant plus player decrease");
            check(bridge.ofLevel(level).get(world.id())==6,"world effect");
            check(bridge.ofItemStack(sword).get(item.id())==2,"item effect retained in actual stack");
            check(!bridge.ofPlayer(b).has(player.id()),"other player unchanged");
            check(!manager.hasVariableValue(b,player),"new player variable has no implicit ownership");
            check(!manager.hasVariableValue(a,world),"world variable never becomes player value");
            check(!a.hasPermissions(2),"test actor has no creator permission");
            CreatorWorkbenchService.executeRequest(a,new com.reality.neoforge.creator.editor.CreatorRequest(UUID.randomUUID(),
                    com.reality.neoforge.creator.editor.CreatorRequest.Operation.SET_VALUE,store.catalog().revision(),
                    "{\"variable\":\"creator_test:player\",\"value\":999}"));
            check(bridge.ofPlayer(a).get(player.id())==9,"server rejects unauthorized workbench mutation");
            cow.invulnerableTime=0;cow.hurt(cow.damageSources().playerAttack(a),1);
            check(bridge.ofPlayer(a).get(player.id())==9,"false item condition blocks all effects");
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent(b));
            check(bridge.ofPlayer(b).get(player.id())==10,"join event conditional grant");
            check(bridge.ofPlayer(b).get(auto.id())==42,"automatic player assignment");
            bridge.ofPlayer(b).set(player.id(),37);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent(b));
            check(bridge.ofPlayer(b).get(player.id())==37,"repeated grant preserves existing value");
            manager.getPlayerStateService().save(a.getUUID());manager.getPlayerStateService().unload(a.getUUID());
            check(manager.getPlayerStateService().getOrCreate(a.getUUID()).get(player)==9,"player disk reload");
            mod.getWorldVariableStorage().save(bridge.ofLevel(level));
            var restored=com.reality.core.holder.SimpleVariableHolder.world();mod.getWorldVariableStorage().load(restored);
            check(restored.get(world.id())==6,"world disk reload");
            check(new CreatorWorkspaceStore(testData).catalog().graphs().size()==2,"graph disk reload");
            RealityMod.LOGGER.info("CREATOR_V0_INTEGRATION_PASS: real damage, conditional grant, automatic grant, multi-holder effects, no reset, persistence");
            h.succeed();
        } finally {CreatorWorkbenchService.start(level.getServer(),data);a.discard();b.discard();}
    }
    private static VariableDefinition definition(String id,VariableDomain domain,double initial){return new VariableDefinition(VariableId.parse("creator_test:"+id),id,VariableType.FLOAT,0,0,initial,"",domain,false,false);}
    private static Node node(Kind kind,Subject subject,String id,double value){return new Node(UUID.randomUUID(),kind,subject,id,ComparisonOperator.GREATER_THAN,value,0,0);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}

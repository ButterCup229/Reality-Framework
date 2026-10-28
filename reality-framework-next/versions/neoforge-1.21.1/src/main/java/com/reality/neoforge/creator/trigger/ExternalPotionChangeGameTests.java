package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.effect.ExternalPotionFlowGameTests;
import com.reality.neoforge.creator.effect.ExternalPotionGameTests;

import com.google.gson.*;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_change_potion_qa") @PrefixGameTestTemplate(false)
public final class ExternalPotionChangeGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="potion_change",timeoutTicks=80)
    public static void delivered_change_watch_keeps_original_targets_and_causality(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("potion-change-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var stranger=new ExternalEditorGameTests.Actor(level);var players=List.of(actor,a,b,stranger);var leave=ExternalEditorGameTests.onlineForTest(server,actor,a,b,stranger);
        var clouds=new ArrayList<AreaEffectCloud>();var finished=new boolean[1];
        Runnable cleanup=()->{if(finished[0])return;finished[0]=true;clouds.forEach(Entity::discard);players.forEach(Entity::discard);leave.run();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var p:players)mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalPotionFlowGameTests.combination();var board=ExternalPotionFlowGameTests.board(doc);board.addProperty("id","potion-change");
            for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.get("id").getAsString().equals("wait")){
                n.add("events",JsonParser.parseString("[\"potion_pulse\",\"change\"]"));n.addProperty("eventMode","all");n.addProperty("watchMode","selected");n.add("watches",JsonParser.parseString("[{\"source\":\"target\",\"ref\":\"potionqa:p\"}]"));
            }}
            ExternalContentDelivery.give(actor,doc,"potion-change");var bridge=mod.getHolderBridge();var pv=VariableId.parse("potionqa:p");var wv=VariableId.parse("potionqa:w");var iv=VariableId.parse("potionqa:i");
            for(var p:players)bridge.ofPlayer(p).set(pv,p==actor?10:20);bridge.ofLevel(level).set(wv,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));a.setPos(center);b.setPos(center.add(1,0,0));stranger.setPos(center.add(12,0,0));for(var p:List.of(a,b,stranger))level.addNewPlayer(p);
            ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(level,actor),center);
            for(var entity:level.getAllEntities())if(entity instanceof AreaEffectCloud cloud&&!BlueprintPotionRuntime.payloadStack(cloud).isEmpty())clouds.add(cloud);
            check(clouds.size()==1,"one native potion cloud");var cloud=clouds.getFirst();var source=new net.minecraft.world.item.ItemStack[]{BlueprintPotionRuntime.payloadStack(cloud)};var originalIdentity=BlueprintStacks.eventIdentity(source[0]);
            bridge.ofPlayer(a).set(pv,19);bridge.ofPlayer(stranger).set(pv,19);
            h.runAfterDelay(3,()->guarded.accept(()->{try{
                var rows=new CanvasDeferredStore(workspace).catalog().tasks();check(rows.size()==1&&rows.getFirst().target().equals(a.getUUID())&&rows.getFirst().changeTrace()!=null,"only A changed and has a causal wait; stranger has no delivered lane");
                var accepted=BlueprintPotionRuntime.payloadStack(cloud).getComponentsPatch();CreatorWorkbenchService.start(server,workspace);
                check(BlueprintPotionRuntime.payloadStack(cloud).getComponentsPatch().equals(accepted),"service reload retains successful live progress before any native entity save");
            }catch(java.io.IOException e){throw new RuntimeException(e);}}));
            h.runAfterDelay(15,()->guarded.accept(()->{
                BlueprintDeferredRuntime.tick(server);source[0]=BlueprintPotionRuntime.payloadStack(cloud);check(bridge.ofPlayer(a).get(pv)==18&&bridge.ofPlayer(b).get(pv)==20&&bridge.ofLevel(level).get(wv)==99,"original A lane alone settles after reload");check(bridge.ofItemStack(source[0]).get(iv)==7,"live potion keeps its own output, actual="+bridge.ofItemStack(source[0]).get(iv));
                check(BlueprintStacks.eventIdentity(source[0]).equals(originalIdentity),"native payload reload and holder access must not reidentify the original as a duplicate");
                bridge.ofPlayer(b).set(pv,19);bridge.ofPlayer(a).set(pv,17);
            }));
            h.runAfterDelay(18,()->guarded.accept(()->{try{
                var rows=new CanvasDeferredStore(workspace).catalog().tasks();check(rows.size()==1&&rows.getFirst().target().equals(b.getUUID()),"B independent completion; A needs a new pulse; actual targets="+rows.stream().map(t->t.target().equals(a.getUUID())?"A":t.target().equals(b.getUUID())?"B":String.valueOf(t.target())).toList()+"; progress="+progress(BlueprintPotionRuntime.payloadStack(cloud),a.getUUID(),b.getUUID()));cloud.discard();
            }catch(java.io.IOException e){throw new RuntimeException(e);}}));
            h.runAfterDelay(29,()->guarded.accept(()->{try{
                BlueprintDeferredRuntime.tick(server);check(bridge.ofPlayer(b).get(pv)==18&&bridge.ofPlayer(a).get(pv)==17&&bridge.ofLevel(level).get(wv)==98,"accepted original target output survives destroyed payload without new actions");
                check(bridge.ofItemStack(source[0]).get(iv)==7&&bridge.ofPlayer(stranger).get(pv)==19,"destroyed self skipped; unhit player unchanged");check(new CanvasDeferredStore(workspace).catalog().tasks().isEmpty(),"causal waits consumed once");
                RealityMod.LOGGER.info("POTION_CHANGE_NATIVE_PASS targeted watch, independent recipient lanes, causal delayed completion, reload and destroyed-source boundary");h.succeed();
            }catch(java.io.IOException e){throw new RuntimeException(e);}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    private static String progress(net.minecraft.world.item.ItemStack stack,UUID a,UUID b){
        var data=stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).getUnsafe().getCompound("reality:canvas_combinations");
        return data.toString().replace(a.toString(),"A").replace(b.toString(),"B");
    }
    private ExternalPotionChangeGameTests(){}
}

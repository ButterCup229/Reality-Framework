package com.reality.neoforge.creator.effect;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalStatusGameTests {
    static final VariableId P=VariableId.parse("statusqa:p"),W=VariableId.parse("statusqa:w"),I=VariableId.parse("statusqa:i"),E=VariableId.parse("statusqa:e");
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"statusqa:p","domain":"player","initial":50},{"id":"statusqa:w","domain":"world","initial":50},{"id":"statusqa:i","domain":"item","initial":8}],"canvas":{"boards":[{"id":"statuses","name":"临时状态测试","values":{"statusqa:i":8},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"use","type":"function","ability":"use_air","parentId":"root","params":{}},
        {"id":"actor","type":"effect","effect":"buff","target":"actor","ref":"statusqa:p","value":10,"text":"statusqa:bonus","duration":40,"enabled":true},
        {"id":"world","type":"effect","effect":"buff","target":"world","ref":"statusqa:w","value":-4,"text":"statusqa:world","duration":40,"enabled":true},
        {"id":"self","type":"effect","effect":"buff","target":"self","ref":"statusqa:i","value":3,"text":"statusqa:self","duration":40,"enabled":true}],
        "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"use","to":"actor","port":"next"},{"from":"use","to":"world","port":"next"},{"from":"use","to":"self","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="external_entity_variables",timeoutTicks=80)
    public static void entity_sparse_reads_sources_notifications_and_expiry(GameTestHelper h)throws Exception{
        var level=h.getLevel();var bridge=RealityMod.getInstance().getHolderBridge();
        var id=VariableId.parse("entitystateqa:charge");
        RealityMod.getInstance().getPlayerStateManager().ensureDefinitions(List.of(new VariableDefinition(id,"Entity charge",VariableType.FLOAT,0,1,50,"",VariableDomain.ENTITY,false,false)));
        var pig=h.spawn(EntityType.PIG,1,2,1);pig.setNoAi(true);pig.setNoGravity(true);
        var expiryProbe=EntityType.PIG.create(level);
        var holder=bridge.ofEntity(pig);var before=pig.getPersistentData().copy();var changes=new ArrayList<VariableChangeJournal.Change>();
        Runnable cleanup=()->{VariableChangeJournal.listen(null);pig.discard();expiryProbe.discard();ExternalRuleService.refreshChangeListener();};
        try{
            VariableChangeJournal.listen(changes::addAll);
            for(int n=0;n<10_000;n++){check(bridge.ofEntity(pig)==holder,"one holder per physical loaded entity");holder.get(id);holder.has(id);holder.snapshot();holder.effectiveSnapshot();holder.grantSources();}
            check(before.equals(pig.getPersistentData())&&changes.isEmpty(),"10000 empty reads neither create entity tags nor publish events");
            holder.set(id,50);holder.set(id,50);holder.add(id,0);check(changes.size()==1&&changes.getFirst().before()==null&&changes.getFirst().after()==50,"binding once; same-value writes remain inert");changes.clear();
            long now=holder.gameTime();holder.modifiers(List.of(new TemporaryModifier("entitystateqa:bonus",id.toString(),10,now+10)));
            holder.modifiers(List.of(new TemporaryModifier("entitystateqa:bonus",id.toString(),10,now+12)));
            check(changes.size()==1&&changes.getFirst().before()==50&&changes.getFirst().after()==60,"entity status refresh changes no effective value");changes.clear();
            holder.set(id,20);check(holder.get(id)==30&&changes.size()==1&&changes.getFirst().after()==30,"base edits retain modifiers");changes.clear();
            try(var ignored=VariableChangeJournal.batch()){holder.set(id,99);holder.set(id,20);}check(changes.isEmpty(),"aborted journal transaction publishes no intermediate values");
            holder.grantSource(id,"entitystateqa:zone");var saved=new net.minecraft.nbt.CompoundTag();check(pig.save(saved),"real entity NBT saved");
            var clone=EntityType.loadEntityRecursive(saved,level,e->e);check(clone!=null,"entity NBT loaded");clone.setUUID(UUID.randomUUID());var cloned=bridge.ofEntity(clone);
            check(cloned.get(id)==30&&"entitystateqa:zone".equals(cloned.grantSource(id)),"status, base and grant source survive NBT independently");
            cloned.removeExplicit(id);check(changes.size()==1&&changes.getFirst().before()==30&&changes.getFirst().after()==null&&!cloned.has(id)&&cloned.modifiers().isEmpty()&&cloned.grantSource(id)==null,"unbind emits one final change and clears its provenance and modifiers");clone.discard();changes.clear();
            var probeHolder=bridge.ofEntity(expiryProbe);probeHolder.set(id,20);probeHolder.modifiers(List.of(new TemporaryModifier("entitystateqa:probe",id.toString(),10,now+12)));
            ExternalRuleService.refreshChangeListener();
            h.runAfterDelay(14,()->{try{
                check(holder.get(id)==20&&holder.modifiers().isEmpty(),"native entity ticks settle expired state without UI reads");
                // The second, unspawned probe uses the exact native tick adapter under a scoped
                // listener. Other GameTests may legitimately rebuild the global runtime listener.
                changes.clear();VariableChangeJournal.listen(changes::addAll);
                for(int i=0;i<2;i++)com.reality.neoforge.holder.EntityVariableLifecycle.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(expiryProbe));
                var ownChanges=changes.stream().filter(c->c.key().holder().equals(expiryProbe.getStringUUID())).toList();
                check(ownChanges.size()==1&&ownChanges.getFirst().before()==30&&ownChanges.getFirst().after()==20,"expiry adapter emits exactly one effective change: "+ownChanges);
                check("entitystateqa:zone".equals(holder.grantSource(id)),"expiry does not remove base binding or grant provenance");
                var stale=EntityType.PIG.create(level);var staleValues=new net.minecraft.nbt.CompoundTag();staleValues.putDouble(id.toString(),20);stale.getPersistentData().put("reality:variables",staleValues);
                com.reality.neoforge.holder.TemporaryModifierData.write(stale.getPersistentData(),List.of(new TemporaryModifier("entitystateqa:stale",id.toString(),10,now)));
                var staleHolder=bridge.ofEntity(stale);changes.clear();check(staleHolder.get(id)==20&&!staleHolder.modifiers().isEmpty(),"read ignores expiry but does not clean loaded historical NBT");
                com.reality.neoforge.holder.EntityVariableLifecycle.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Pre(stale));check(staleHolder.modifiers().isEmpty()&&changes.isEmpty(),"first loaded historical expiry cleans silently without replay");stale.discard();
                RealityMod.LOGGER.info("EXTERNAL_ENTITY_VARIABLE_PASS sparse reads, shared holder, committed changes, provenance, NBT, removal and actual tick expiry");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_statuses",timeoutTicks=110)
    public static void native_use_base_edits_transfer_reload_and_real_expiry(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);CreatorWorkbenchService.start(server,data.resolve("statuses-"+UUID.randomUUID()));
        Runnable cleanup=()->{a.discard();b.discard();unregister.run();CreatorWorkbenchService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            ExternalContentDelivery.give(a,document(),"statuses");var stack=a.getMainHandItem();var bridge=mod.getHolderBridge();var ah=bridge.ofPlayer(a);var bh=bridge.ofPlayer(b);var world=bridge.ofLevel(level);var own=bridge.ofItemStack(stack);
            ah.set(P,50);bh.set(P,50);world.set(W,50);stack.use(level,a,InteractionHand.MAIN_HAND);
            check(ah.get(P)==60&&bh.get(P)==50&&world.get(W)==46&&own.get(I)==11,"native use applies isolated player, world and exact-item statuses");
            check(ah.getRaw(P).orElseThrow()==50&&world.snapshot().get(W)==50&&own.snapshot().get(I)==8,"persistent base values are untouched");
            var refs=List.of(StudioDataInput.variable(VariableDomain.PLAYER,P.toString()),StudioDataInput.variable(VariableDomain.WORLD,W.toString()),StudioDataInput.variable(VariableDomain.ITEM,I.toString()));
            var patch=stack.getComponentsPatch();for(int n=0;n<10000;n++){var input=new BlueprintContext(stack,level,a,refs);check(input.variable(VariableDomain.PLAYER,P).orElseThrow()==60&&input.variable(VariableDomain.WORLD,W).orElseThrow()==46&&input.variable(VariableDomain.ITEM,I).orElseThrow()==11,"conditions read effective values");}
            check(patch.equals(stack.getComponentsPatch()),"10000 condition reads do not rewrite item data");
            ah.set(P,20);world.set(W,20);own.set(I,20);check(ah.get(P)==30&&world.get(W)==16&&own.get(I)==23,"set edits base, status remains independent");
            String identity=own.holderId();var saved=stack.save(server.registryAccess());stack.setCount(0);a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var restored=ItemStack.parse(server.registryAccess(),saved).orElseThrow();b.setItemInHand(InteractionHand.MAIN_HAND,restored);var transferred=bridge.ofItemStack(restored);
            check(transferred.holderId().equals(identity)&&transferred.get(I)==23&&bh.get(P)==50&&ah.get(P)==30,"NBT reload and transfer preserve item status, never transfer actor status");
            var entity=EntityType.PIG.create(level);var def=new VariableDefinition(E,"entity status",VariableType.FLOAT,0,1,50,"",VariableDomain.ENTITY,false,false);mod.getPlayerStateManager().ensureDefinitions(List.of(def));var entityHolder=bridge.ofEntity(entity);entityHolder.set(E,50);entityHolder.modifiers(List.of(new TemporaryModifier("statusqa:entity",E.toString(),5,level.getGameTime()+40)));entityHolder.add(E,-10);check(entityHolder.get(E)==45&&entityHolder.getRaw(E).orElseThrow()==40,"entity additions edit base");
            var tag=new net.minecraft.nbt.CompoundTag();check(entity.save(tag),"native entity save includes type identity");entity.discard();var copy=EntityType.loadEntityRecursive(tag,level,e->e);check(copy!=null&&bridge.ofEntity(copy).get(E)==45,"entity statuses survive native NBT load");copy.discard();
            h.runAfterDelay(41,()->{try{
                check(ah.get(P)==20&&world.get(W)==20&&transferred.get(I)==20,"real game time expiry reveals latest bases");
                check(new BlueprintContext(restored,level,b,refs).variable(VariableDomain.ITEM,I).orElseThrow()==20,"item conditions leave temporary form after expiry");
                check(ah.modifiers().isEmpty(),"player expiry also removes persisted entry for network resync");
                transferred.removeExplicit(I);transferred.set(I,20);check(transferred.modifiers().isEmpty()&&transferred.get(I)==20,"unbind clears expired physical status too");
                RealityMod.LOGGER.info("EXTERNAL_STATUS_PASS native use, base/effective split, 10000 read-only samples, player isolation, transfer, item/entity NBT and actual expiry");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

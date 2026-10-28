package com.reality.neoforge.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalBlockOverrideGameTests {
    private static final VariableId OWN=VariableId.parse("overrideqa:own"),WORLD=VariableId.parse("overrideqa:world");
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"overrideqa:own","domain":"block","initial":7},{"id":"overrideqa:world","domain":"world","initial":0}],"canvas":{"boards":[{"id":"overrideqa","name":"单实例测试","nodes":[
      {"id":"root","type":"object","kind":"block","values":{"overrideqa:own":7},"props":{"appearance":"minecraft:chest"}},
      {"id":"interact","type":"trigger","event":"interact","players":{"mode":"user"}},
      {"id":"out","type":"effect","effect":"add","target":"self","ref":"overrideqa:own","value":1},
      {"id":"inventory","type":"function","ability":"container","parentId":"root","enabled":true,"params":{"container":true},"slots":[{"slot":0,"item":"minecraft:diamond","count":4}]}],"edges":[
      {"from":"root","to":"interact","port":"next"},{"from":"interact","to":"out","port":"next"},{"from":"root","to":"inventory","port":"next","mount":true}]}]}}}}
      """).getAsJsonObject();}
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject node(JsonObject doc,String id){for(var raw:board(doc).getAsJsonArray("nodes"))if(raw.getAsJsonObject().get("id").getAsString().equals(id))return raw.getAsJsonObject();throw new AssertionError(id);}
    private static BlockBlueprint flow(JsonObject doc){return ExternalContentCompiler.compile(doc,"overrideqa").item().placements().values().iterator().next();}
    private static void refused(Checked action,String message)throws Exception{try{action.run();throw new AssertionError(message);}catch(IllegalStateException|IllegalArgumentException expected){}}
    private interface Checked{void run()throws Exception;}
    private static final class Fixture implements AutoCloseable{
        final GameTestHelper h;final ExternalEditorGameTests.Actor actor;final Path data,isolated;final Runnable online;final List<BlockPos> positions=new ArrayList<>();boolean closed;
        Fixture(GameTestHelper h)throws Exception{this.h=h;var server=h.getLevel().getServer();data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();isolated=data.resolve("override-qa-"+UUID.randomUUID());actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;online=ExternalEditorGameTests.onlineForTest(server,actor);CreatorWorkbenchService.start(server,isolated);}
        BlueprintBlockEntity place(JsonObject doc,int x){ExternalContentDelivery.give(actor,doc,"overrideqa");var stack=actor.getMainHandItem();var item=BlueprintItem.definition(stack,h.getLevel()).orElseThrow();var pos=h.absolutePos(new BlockPos(x,2,1));positions.add(pos);h.getLevel().setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)h.getLevel().getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),stack);actor.setPos(pos.getX()+1,pos.getY(),pos.getZ());block.holderId();return block;}
        BlueprintBlockOverrides.Snapshot read(BlueprintBlockEntity block){return BlueprintBlockOverrides.readLoaded(actor,block.getLevel().dimension().location().toString(),block.getBlockPos());}
        BlueprintBlockOverrides.Snapshot apply(BlueprintBlockEntity block,BlockBlueprint flow)throws Exception{var current=read(block);return BlueprintBlockOverrides.apply(actor,current.locator(),current.revision(),current.effectiveHash(),flow);}
        void later(int ticks,Checked action){h.runAfterDelay(ticks,()->{try{action.run();}catch(Throwable error){close();throw new AssertionError(error);}});}
        @Override public void close(){if(closed)return;closed=true;for(var pos:positions)h.getLevel().removeBlock(pos,false);online.run();CreatorWorkbenchService.start(actor.getServer(),data);actor.discard();}
    }
    private static CompoundTag physical(BlueprintBlockEntity block){return block.saveWithFullMetadata(block.getLevel().registryAccess());}

    @GameTest(template="empty",batch="external_bulk_template",timeoutTicks=200)
    public static void hundred_instances_update_once_keep_values_and_restore_latest_template(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=document();ExternalContentDelivery.give(f.actor,doc,"overrideqa");var stack=f.actor.getMainHandItem().copy();
            var item=BlueprintItem.definition(stack,h.getLevel()).orElseThrow();var blocks=new ArrayList<BlueprintBlockEntity>();var identities=new HashSet<String>();
            for(int i=0;i<100;i++){
                var pos=h.absolutePos(new BlockPos(1+i%10,2,1+i/10));f.positions.add(pos);h.getLevel().setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());
                var block=(BlueprintBlockEntity)h.getLevel().getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),stack);
                block.set(OWN,100+i);check(identities.add(block.holderId()),"each placed instance has its own identity");blocks.add(block);
            }
            var first=blocks.getFirst();f.actor.setPos(first.getBlockPos().getX()+1,first.getBlockPos().getY(),first.getBlockPos().getZ());
            var independent=doc.deepCopy();node(independent,"root").getAsJsonObject("props").addProperty("appearance","minecraft:barrel");f.apply(first,flow(independent));
            node(doc,"root").getAsJsonObject("props").addProperty("appearance","minecraft:dirt");
            long start=System.nanoTime();ExternalContentDelivery.publish(f.actor,doc,"overrideqa");long elapsed=System.nanoTime()-start;
            for(int i=0;i<blocks.size();i++){
                var block=blocks.get(i);check(block.get(OWN)==100+i&&identities.contains(block.holderId()),"template publication preserves all own values and identities");
                check(block.resolve(f.actor).appearance().equals(i==0?"minecraft:barrel":"minecraft:dirt"),"99 inheritors update, independent instance stays frozen");
            }
            CreatorWorkbenchService.start(f.actor.getServer(),f.isolated);var current=f.read(first);
            BlueprintBlockOverrides.restore(f.actor,current.locator(),current.revision(),current.effectiveHash());
            for(int i=0;i<blocks.size();i++)check(blocks.get(i).get(OWN)==100+i&&blocks.get(i).resolve(f.actor).appearance().equals("minecraft:dirt"),"reload and restore use latest template without resetting data");
            RealityMod.LOGGER.info("EXTERNAL_BULK_TEMPLATE_PASS 100 distinct blocks, 99 inherit + 1 override, single publication {} ms, service reload and restore; not a GPU measurement",elapsed/1_000_000d);h.succeed();
        }
    }

    @GameTest(template="empty",batch="external_block_instance_editor",timeoutTicks=100)
    public static void editor_uses_accepted_source_and_never_replaces_world_draft(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=document();var block=f.place(doc,1);block.set(OWN,19);var target=f.read(block);var draft=doc.deepCopy();node(draft,"root").getAsJsonObject("props").addProperty("appearance","minecraft:gold_block");var draftBefore=draft.deepCopy();
            var request=new JsonObject();request.addProperty("operation","read");request.add("locator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(target.locator()));
            var read=ExternalBlockInstanceEditor.execute(f.actor,request,draft);check(read.get("editable").getAsBoolean(),"accepted source available independently of newer draft");
            var source=read.getAsJsonObject("document");check(node(source,"root").getAsJsonObject("props").get("appearance").getAsString().equals("minecraft:chest"),"new draft does not impersonate accepted source");
            check(read.getAsJsonObject("locator").get("position").getAsJsonPrimitive().isString(),"packed position travels losslessly as decimal string");
            node(source,"root").getAsJsonObject("props").addProperty("appearance","minecraft:barrel");request.addProperty("operation","apply");request.add("locator",read.get("locator"));request.add("expectedRevision",read.get("revision"));request.add("expectedHash",read.get("effectiveHash"));request.add("document",source);
            var physical=physical(block);var applied=ExternalBlockInstanceEditor.execute(f.actor,request,draft);check(block.resolve(f.actor).appearance().equals("minecraft:barrel")&&physical(block).equals(physical),"editor changes only configuration");check(draft.equals(draftBefore),"instance scratch never mutates template author draft");
            refused(()->ExternalBlockInstanceEditor.execute(f.actor,request,draft),"stale apply accepted");
            request.addProperty("operation","restore");request.add("expectedRevision",applied.get("revision"));request.add("expectedHash",applied.get("effectiveHash"));var restored=ExternalBlockInstanceEditor.execute(f.actor,request,draft);check(block.resolve(f.actor).appearance().equals("minecraft:chest")&&block.get(OWN)==19,"restore inherits template and keeps own data");
            var noSource=doc.deepCopy();node(noSource,"root").getAsJsonObject("props").addProperty("appearance","minecraft:dirt");f.apply(block,flow(noSource));request.addProperty("operation","read");var missing=ExternalBlockInstanceEditor.execute(f.actor,request,draft);check(!missing.get("editable").getAsBoolean()&&!missing.has("document"),"unpublished override with no matching source is not reconstructed from wrong draft");
            request.addProperty("operation","restore");request.add("expectedRevision",missing.get("revision"));request.add("expectedHash",missing.get("effectiveHash"));ExternalBlockInstanceEditor.execute(f.actor,request,draft);
            check(block.resolve(f.actor).appearance().equals("minecraft:chest"),"missing source can still restore inheritance");
            RealityMod.LOGGER.info("EXTERNAL_BLOCK_INSTANCE_EDITOR_PASS accepted source, exact position, isolated scratch, CAS, missing source and restore");h.succeed();
        }
    }

    @GameTest(template="empty",batch="external_block_override_cas",timeoutTicks=100)
    public static void one_instance_freezes_full_behavior_and_restore_keeps_all_physical_data(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var worldId=VariableId.parse("overrideqa:unused_"+UUID.randomUUID().toString().replace("-",""));
            var doc=document();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(1).getAsJsonObject().addProperty("id",worldId.toString());
            var first=f.place(doc,1);var second=f.place(doc,3);first.set(OWN,21);var original=f.read(first);
            var store=BlueprintContainers.store(f.actor.getServer());var spec=BlueprintContainers.selected(first,f.actor);var pos=first.getBlockPos();var location=new com.reality.core.container.ContainerLocation(first.getLevel().dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ());
            var inv=store.open(first.containerInstance(),location,spec.branch(),f.actor.getUUID(),spec::contents);store.update(first.containerInstance(),location,inv,List.of(new com.reality.core.container.ContainerItem(0,"minecraft:emerald",11,null)));var inventory=store.find(first.containerInstance()).orElseThrow();
            var custom=doc.deepCopy();node(custom,"root").getAsJsonObject("props").addProperty("appearance","minecraft:barrel");node(custom,"out").addProperty("value",5);
            board(custom).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"world-check\",\"type\":\"check\",\"mode\":\"all\",\"priority\":1,\"conditions\":[{\"source\":\"world\",\"ref\":\"overrideqa:world\",\"op\":\"<\",\"right\":\"number\",\"value\":-999}]}"));
            node(custom,"world-check").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("ref",worldId.toString());
            board(custom).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"rare\",\"type\":\"object\",\"kind\":\"block\",\"props\":{\"appearance\":\"minecraft:gold_block\"}}"));
            board(custom).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"world-check\",\"port\":\"next\"}"));board(custom).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"world-check\",\"to\":\"rare\",\"port\":\"yes\"}"));
            var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();var world=RealityMod.getInstance().getHolderBridge().ofLevel(h.getLevel());
            check(!registry.contains(worldId)&&!world.has(worldId),"unused database entry was neither published nor bound by the original template");
            var request=new JsonObject();request.addProperty("operation","apply");request.add("locator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(original.locator()));request.addProperty("expectedRevision",original.revision());request.addProperty("expectedHash",original.effectiveHash());request.add("document",custom);
            var staleRequest=request.deepCopy();staleRequest.addProperty("expectedHash","stale");refused(()->ExternalBlockInstanceEditor.execute(f.actor,staleRequest,doc),"stale apply accepted before definition import");check(!registry.contains(worldId),"CAS rejection never registers new definitions");
            var invalid=custom.deepCopy();node(invalid,"root").getAsJsonObject("props").addProperty("appearance","minecraft:missing_override_test_block");var rejected=request.deepCopy();rejected.add("document",invalid);
            refused(()->ExternalBlockInstanceEditor.execute(f.actor,rejected,doc),"invalid instance appearance accepted");check(!registry.contains(worldId)&&f.read(first).revision()==original.revision(),"failed instance preflight does not import definitions or commit configuration");
            var blockedSource=f.isolated.resolve("block-author-sources").resolve(original.locator().item()+"-"+BlueprintBlockOverrides.fingerprint(flow(custom))+".json");java.nio.file.Files.createDirectory(blockedSource);
            try{try{ExternalBlockInstanceEditor.execute(f.actor,request,doc);throw new AssertionError("author source write obstruction accepted");}catch(java.io.IOException expected){check(!registry.contains(worldId)&&f.read(first).revision()==original.revision(),"author source save failure never imports definitions or applies instance");}}finally{java.nio.file.Files.delete(blockedSource);}
            var before=physical(first);ExternalBlockInstanceEditor.execute(f.actor,request,doc);var changed=f.read(first);
            check(registry.contains(worldId)&&!world.has(worldId),"instance apply imports a new referenced definition without granting a world value");world.set(worldId,0);
            check(changed.mode().equals("override")&&changed.locator().equals(original.locator())&&physical(first).equals(before),"apply only changes configuration layer, not physical NBT or identity");
            check(BlueprintBlockOverrides.worldReferences().contains(worldId.toString()),"loaded override contributes world rendering dependencies");
            check(first.resolve(f.actor).appearance().equals("minecraft:barrel")&&second.resolve(f.actor).appearance().equals("minecraft:chest"),"only selected instance receives appearance");
            BlueprintBlockRuntime.interact(first,f.actor);BlueprintBlockRuntime.interact(second,f.actor);check(first.get(OWN)==26&&second.get(OWN)==8,"same resolver controls complete event behavior, not appearance only");
            var publicTag=first.getUpdateTag(h.getLevel().registryAccess());var projection=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(publicTag.getString("instanceFlow"),BlockBlueprint.class);
            check(projection.events().isEmpty()&&projection.initialValues().isEmpty()&&projection.properties().values().stream().allMatch(p->p.container()==null),"client projection omits events, initial values and inventory seeds");
            check(publicTag.getList("instanceInteractions",net.minecraft.nbt.Tag.TAG_STRING).stream().anyMatch(value->value.getAsString().equals(first.resolve(f.actor).stateId().toString())),"stripped projection still predicts consumption without leaking events or inventory");
            check(!publicTag.contains("blockInstance")&&!publicTag.contains("blockLocation")&&!publicTag.contains("combinations")&&!publicTag.contains("revision"),"client projection omits authoritative locator revision and progress");
            f.actor.admin=false;refused(()->f.read(first),"non-creator can read instance");f.actor.admin=true;
            refused(()->BlueprintBlockOverrides.restore(f.actor,original.locator(),original.revision(),original.effectiveHash()),"stale edit accepted");
            node(doc,"root").getAsJsonObject("props").addProperty("appearance","minecraft:dirt");node(doc,"out").addProperty("value",2);ExternalContentDelivery.publish(f.actor,doc,"overrideqa");
            check(first.resolve(f.actor).appearance().equals("minecraft:barrel")&&second.resolve(f.actor).appearance().equals("minecraft:dirt"),"template update skips frozen instance but updates inheritor");
            CreatorWorkbenchService.start(f.actor.getServer(),f.isolated);check(first.resolve(f.actor).appearance().equals("minecraft:barrel"),"world-only override survives service reload");
            var current=f.read(first);before=physical(first);BlueprintBlockOverrides.restore(f.actor,current.locator(),current.revision(),current.effectiveHash());
            check(physical(first).equals(before)&&store.find(first.containerInstance()).orElseThrow().equals(inventory),"restore never reinitializes data or reseeds container contents");
            check(first.resolve(f.actor).appearance().equals("minecraft:dirt")&&!first.getUpdateTag(h.getLevel().registryAccess()).contains("instanceFlow"),"restore uses latest template and clears client projection");
            check(!BlueprintBlockOverrides.worldReferences().contains(worldId.toString()),"restore releases override-only world subscriptions");
            var stale=f.read(first);h.getLevel().setBlockAndUpdate(first.getBlockPos(),Blocks.AIR.defaultBlockState());var replacement=f.place(doc,1);
            refused(()->BlueprintBlockOverrides.apply(f.actor,stale.locator(),stale.revision(),stale.effectiveHash(),flow(custom)),"old position selector borrowed a replacement instance");check(!replacement.holderId().equals(stale.locator().instance().toString()),"new physical block has distinct UUID");
            f.apply(replacement,flow(custom));replacement.onChunkUnloaded();check(BlueprintBlockOverrides.loadedOverrides()==0&&BlueprintBlockOverrides.worldReferences().isEmpty(),"unload releases all loaded override references without deleting durable configuration");
            RealityMod.LOGGER.info("EXTERNAL_BLOCK_OVERRIDE_CAS_PASS isolated full flow, permission, stale/CAS replacement, template freeze, restore, persistent inventory/NBT, public projection and subscription release");h.succeed();
        }
    }

    @GameTest(template="empty",batch="external_block_override_delay",timeoutTicks=100)
    public static void delayed_effects_use_frozen_override_and_do_not_execute_changed_behavior(GameTestHelper h)throws Exception{
        var f=new Fixture(h);try{
            var doc=document();node(doc,"interact").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));var block=f.place(doc,1);f.apply(block,flow(doc));
            check(BlueprintBlockRuntime.interact(block,f.actor)&&BlueprintDeferredRuntime.rows().size()==1,"frozen flow enqueues real delayed event");
            var latest=doc.deepCopy();node(latest,"out").addProperty("value",9);ExternalContentDelivery.publish(f.actor,latest,"overrideqa");CreatorWorkbenchService.start(f.actor.getServer(),f.isolated);
            f.later(8,()->{check(block.get(OWN)==8&&BlueprintDeferredRuntime.rows().isEmpty(),"restart and template change retain original overridden delayed action");BlueprintBlockRuntime.interact(block,f.actor);var visual=doc.deepCopy();node(visual,"root").getAsJsonObject("props").addProperty("appearance","minecraft:barrel");f.apply(block,flow(visual));});
            f.later(16,()->{check(block.get(OWN)==9&&BlueprintDeferredRuntime.rows().isEmpty(),"pure appearance override preserves pending behavior signature");BlueprintBlockRuntime.interact(block,f.actor);f.apply(block,flow(latest));});
            f.later(24,()->{try{check(block.get(OWN)==9,"changed delayed configuration never substitutes new output");check(BlueprintDeferredRuntime.rows().size()==1&&BlueprintDeferredRuntime.rows().getFirst().status().equals("FAILED"),"changed wait remains available with failure diagnostic");RealityMod.LOGGER.info("EXTERNAL_BLOCK_OVERRIDE_DELAY_PASS world resolver, reload, template independence, appearance-only continuity and changed behavior diagnostic");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_block_override_progress",timeoutTicks=100)
    public static void temporarily_removed_combo_and_clock_resume_their_own_saved_progress(GameTestHelper h)throws Exception{
        var f=new Fixture(h);try{
            var doc=document();node(doc,"interact").add("events",JsonParser.parseString("[\"interact\",\"interact\"]"));node(doc,"interact").addProperty("eventMode","ordered");
            board(doc).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"clock\",\"type\":\"function\",\"ability\":\"tick\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"timerMode\":\"interval\",\"timeUnit\":\"tick\",\"interval\":3,\"repeat\":1}}"));
            board(doc).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"clock-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"overrideqa:world\",\"value\":1}"));
            board(doc).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"clock\",\"port\":\"next\",\"mount\":true}"));board(doc).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"clock\",\"to\":\"clock-out\",\"port\":\"next\"}"));
            var block=f.place(doc,1);var world=RealityMod.getInstance().getHolderBridge().ofLevel(h.getLevel());world.set(WORLD,0);BlueprintBlockRuntime.interact(block,f.actor);
            f.later(6,()->{check(world.get(WORLD)==1&&block.get(OWN)==7,"one-shot clock completed while first ordered interaction remains partial");var original=block.definition().orElseThrow();var none=new BlockBlueprint(original.id(),original.canvas(),original.properties(),original.initialValues(),List.of());f.apply(block,none);BlueprintBlockRuntime.observe(block);});
            f.later(10,()->{var current=f.read(block);var physical=physical(block);BlueprintBlockOverrides.restore(f.actor,current.locator(),current.revision(),current.effectiveHash());check(physical.equals(physical(block)),"restore operation preserves progress bytes");BlueprintBlockRuntime.interact(block,f.actor);check(block.get(OWN)==8,"original ordered progress completes after restore");});
            f.later(18,()->{try{check(world.get(WORLD)==1,"restoring template does not reset exhausted one-shot timer");RealityMod.LOGGER.info("EXTERNAL_BLOCK_OVERRIDE_PROGRESS_PASS combination and completed timer survive absence and restore without resets");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
}

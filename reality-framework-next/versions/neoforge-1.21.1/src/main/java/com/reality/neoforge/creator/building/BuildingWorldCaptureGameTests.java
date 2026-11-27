package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.reality.common.creator.building.BuildingHybridStorage;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import java.util.List;
import java.util.UUID;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("reality_building_qa") @PrefixGameTestTemplate(false)
public final class BuildingWorldCaptureGameTests {
    // Run in its own batch: the other building fixtures temporarily switch the same service to their private stores.
    @GameTest(template="empty", batch="worldCapture", timeoutTicks=400)
    public static void capture_loaded_world_and_reopen_mixed_sections(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var origin = helper.absolutePos(BlockPos.ZERO);
        var min = new BlockPos(origin.getX() & ~15, 144, origin.getZ() & ~15);
        // Start with 32 empty sections. Mark exactly half mixed; the world is read using the normal editor request.
        for (int x=0; x<32; x+=16) for (int z=0; z<32; z+=16) {
            level.getChunk((min.getX()+x)>>4,(min.getZ()+z)>>4);
            for (int y=0; y<128; y+=32) {
                level.setBlockAndUpdate(min.offset(x+3,y+2,z+5),Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(min.offset(x+6,y+3,z+7),Blocks.OAK_STAIRS.defaultBlockState());
            }
        }
        new Run(helper,level,min).start();
    }

    @GameTest(template="empty", batch="captureOwnership", timeoutTicks=100)
    public static void instance_exclusion_backing_and_unloaded_column(GameTestHelper helper) throws Exception {
        var level=helper.getLevel();
        var actor=new ExternalEditorGameTests.Actor(level);
        var at=helper.absolutePos(BlockPos.ZERO);
        var start=new BlockPos(at.getX()&~15,160,at.getZ()&~15);
        var protectedPos=start.offset(18,1,3);
        var machine=start.offset(34,1,3);
        for(int i=0;i<3;i++)level.getChunk((start.getX()>>4)+i,start.getZ()>>4);
        level.setBlockAndUpdate(machine,Blocks.GRANITE.defaultBlockState());
        var backing=BuildingNativeBackings.of(level);var owner=UUID.randomUUID().toString();
        var publisher=RealityMod.getInstance().getRuleLifecycleManager().getPublishService().orElseThrow();
        var target=com.reality.core.rule.model.TargetSelector.instance(new com.reality.neoforge.target.NeoForgeTargetAdapter()
                .fromBlock(level,protectedPos).instanceKey());
        var editor=new com.reality.common.editor.block.BlockRuleEditorService.Stage("reality:san","LESS_THAN",50,"minecraft:stone",1);
        var rules=com.reality.common.editor.block.BlockRuleEditorService.compile(target,List.of(editor));
        java.util.function.Predicate<com.reality.core.rule.model.RuleDefinition> owns=rule->rule.id().equals(rules.getFirst().id());
        try {
            var task=captureFixture(actor,start,start.offset(47,15,15));
            if(task.advance(actor,1,Long.MAX_VALUE,List.of(),128L<<20) || task.visited!=4096 || task.completedSections()!=1 || task.totalSections!=3)
                throw new IllegalStateException("Expected the ordinary section before the new protection rule");
            var publish=publisher.publishScoped(publisher.getPublishedRuleSet().version(),owns,rules,"World capture QA");
            if(!publish.success())throw new IllegalStateException("Could not install instance rule: "+publish.errors());
            backing.update(level,owner,java.util.Map.of(machine,Blocks.CHEST.defaultBlockState()),null,owner::equals);
            if(task.advance(actor,1,Long.MAX_VALUE,List.of(),128L<<20) || task.completedSections()!=1)
                throw new IllegalStateException("An unfinished protected section counted as completed");
            while(!task.advance(actor,4096,Long.MAX_VALUE,List.of(),128L<<20)){
                if(task.visited>=task.total)throw new IllegalStateException("Capture did not terminate");
            }
            if(task.completedSections()!=3)throw new IllegalStateException("Incorrect completed section count");
            var cells=task.data.base();
            if(cells.containsKey(key(protectedPos)) || !cells.containsKey(key(protectedPos.east())) || !cells.containsKey(key(start)))
                throw new IllegalStateException("Instance protection excluded wrong coordinates");
            if(!cells.get(key(machine)).block().equals("minecraft:granite") || !level.getBlockState(machine).is(Blocks.CHEST))
                throw new IllegalStateException("Native backing leaked into capture");
            // At the edge of the loaded columns the first section can be staged, but a missing neighbor aborts the recording.
            int cx=start.getX()>>4,cz=start.getZ()>>4;
            while(level.getChunkSource().getChunk(cx+1,cz,false)!=null)cx++;
            var edge=new BlockPos(cx<<4,176,cz<<4);
            var partial=captureFixture(actor,edge,edge.offset(31,15,15));
            var before=partial.data;
            if(partial.advance(actor,1,Long.MAX_VALUE,List.of(),128L<<20) || partial.visited!=4096)
                throw new IllegalStateException("Expected one staged section");
            try {
                partial.advance(actor,4096,Long.MAX_VALUE,List.of(),128L<<20);
                throw new AssertionError("An unloaded chunk was imported");
            } catch(IllegalStateException expected) {
                if(!expected.getMessage().contains("未加载区块"))throw expected;
            }
            if(partial.data!=before || level.getChunkSource().getChunk(cx+1,cz,false)!=null)
                throw new IllegalStateException("Partial recording was committed or generated a chunk");
        } finally {
            backing.forget(level,owner,id->false);
            publisher.publishScoped(publisher.getPublishedRuleSet().version(),owns,List.of(),"World capture QA cleanup");
            actor.discard();
        }
        helper.succeed();
    }
    @GameTest(template="empty",batch="globalPaletteCapture",timeoutTicks=100)
    public static void global_palette_capture_owns_a_portable_snapshot(GameTestHelper helper) {
        var level=helper.getLevel();
        var actor=new ExternalEditorGameTests.Actor(level);
        var at=helper.absolutePos(BlockPos.ZERO);
        var min=new BlockPos(at.getX()&~15,192,at.getZ()&~15);
        var chunk=level.getChunk(min.getX()>>4,min.getZ()>>4);
        int index=chunk.getSectionIndex(min.getY());
        var original=chunk.getSection(index);
        var section=new net.minecraft.world.level.chunk.LevelChunkSection(level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME));
        var states=Blocks.NOTE_BLOCK.getStateDefinition().getPossibleStates();
        try {
            chunk.getSections()[index]=section;
            for(int i=0;i<300;i++)section.setBlockState(i&15,i>>>8,(i>>>4)&15,states.get(i),false);
            var task=captureFixture(actor,min,min.offset(15,15,15));
            if(!task.advance(actor,1,Long.MAX_VALUE,List.of(),128L<<20) || task.copiedPackedSections!=1)
                throw new AssertionError("Expected one complete wide-palette snapshot");
            for(int i=0;i<300;i++)section.setBlockState(i&15,i>>>8,(i>>>4)&15,Blocks.STONE.defaultBlockState(),false);
            for(int i=0;i<4096;i++){
                var saved=task.data.base().get(key(min.offset(i&15,i>>>8,(i>>>4)&15)));
                var expected=i<300?states.get(i):Blocks.AIR.defaultBlockState();
                if(saved==null || !saved.block().equals(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(expected)))
                    throw new AssertionError("Incorrect global palette capture at "+i);
            }
        } finally {
            chunk.getSections()[index]=original;
            actor.discard();
        }
        helper.succeed();
    }

    private static String key(BlockPos p){return p.getX()+","+p.getY()+","+p.getZ();}
    private static BuildingCaptureTask captureFixture(ExternalEditorGameTests.Actor actor,BlockPos min,BlockPos max){
        var box=new BuildingScene.Box(new BuildingScene.Pos(min.getX(),min.getY(),min.getZ()),new BuildingScene.Pos(max.getX(),max.getY(),max.getZ()));
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"capture",actor.level().dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
        return new BuildingCaptureTask(actor,BuildingScene.Recording.empty(config),0,List.of(new BuildingCaptureTask.Scan("base",false,true,false)),data->"",true);
    }

    private static final class Run {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos min;
        final Path data;
        final ExternalEditorGameTests.Actor actor;
        final Runnable unregister;
        final String id=UUID.randomUUID().toString();
        final Path isolated;
        int round, firstTick;
        long started;
        final JsonObject document = new JsonObject();
        Run(GameTestHelper helper, ServerLevel level, BlockPos min) throws Exception {
            this.helper=helper;this.level=level;this.min=min;
            var server=level.getServer();
            data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
            isolated=data.resolve("world-capture-qa-"+id);
            actor=new ExternalEditorGameTests.Actor(level);
            actor.admin=true;actor.setGameMode(GameType.CREATIVE);
            unregister=ExternalEditorGameTests.onlineForTest(server,actor);
            RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
            actor.setPos(min.getX(),min.getY(),min.getZ());
            var box=new BuildingScene.Box(new BuildingScene.Pos(min.getX(),min.getY(),min.getZ()),new BuildingScene.Pos(min.getX()+31,min.getY()+127,min.getZ()+31));
            var config=new BuildingScene.Config(id,"world capture",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
            var studio=new JsonObject();var scenes=new com.google.gson.JsonArray();scenes.add(new Gson().toJsonTree(config));studio.add("buildingScenes",scenes);
            var content=new JsonObject();content.add("studio",studio);document.add("privateContent",content);
        }
        Path directory(){return isolated.resolve(Integer.toString(round));}
        JsonObject request(String op){
            var r=new JsonObject();r.addProperty("operation",op);r.addProperty("sceneId",id);r.addProperty("cardId","base");r.addProperty("expectedRevision",0);return r;
        }
        void start() throws Exception {
            try {
                BuildingSceneService.start(level.getServer(),directory());
                started=System.nanoTime();firstTick=level.getServer().getTickCount();
                poll(BuildingSceneService.execute(actor,request("capture"),document));
            } catch(Exception e){close();throw e;}
        }
        void poll(JsonObject status) throws Exception {
            if(status.has("scan")){
                helper.runAfterDelay(1,()->{
                    try {poll(BuildingSceneService.execute(actor,request("read"),null));}
                    catch(Exception e){close();throw new IllegalStateException(e);}
                });return;
            }
            long ready=System.nanoTime();
            if(status.getAsJsonArray("entries").isEmpty())throw new IllegalStateException(status.toString());
            BuildingSceneService.flushPendingSaves();long durable=System.nanoTime();
            try(var store=BuildingSceneStore.open(directory(),p->new BuildingHybridStorage(p,BuildingMcaDeltas::new))){
                var row=store.get(id);var draft=row.draft();
                if(row.published()!=null||!draft.initialized("base")||draft.base().size()!=32*128*32)throw new IllegalStateException("Incomplete or published draft");
                var cursor=new BlockPos.MutableBlockPos();
                for(int x=0;x<32;x++)for(int z=0;z<32;z++)for(int y=0;y<128;y++){
                    cursor.set(min.getX()+x,min.getY()+y,min.getZ()+z);
                    var cell=draft.base().get(cursor.getX()+","+cursor.getY()+","+cursor.getZ());
                    if(cell==null||!cell.block().equals(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(level.getBlockState(cursor))))throw new IllegalStateException("Wrong world cell "+cursor);
                }
            }
            RealityMod.LOGGER.info("WORLD_CAPTURE_QA round={} cells=131072 ticks={} readyUs={} flushUs={}",round,level.getServer().getTickCount()-firstTick,(ready-started)/1000,(durable-ready)/1000);
            if(++round==4){close();helper.succeed();}
            else helper.runAfterDelay(1,()->{try{start();}catch(Exception e){throw new IllegalStateException(e);}});
        }
        void close(){unregister.run();actor.discard();BuildingSceneService.start(level.getServer(),data);}
    }
}

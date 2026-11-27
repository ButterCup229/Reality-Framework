package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("reality_building_axiom_loading_qa")
@PrefixGameTestTemplate(false)
public final class BuildingAxiomLoadingGameTests {
    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    private static BuildingScene.Pos point(BlockPos pos) {
        return new BuildingScene.Pos(pos.getX(), pos.getY(), pos.getZ());
    }

    private static void submit(ServerPlayer player, Map<BlockPos,BlockState> cells) {
        var iterator = List.of(cells).iterator();
        BuildingExternalEdits.submit(player, new BuildingExternalEdits.Cursor() {
            public boolean hasNext() { return iterator.hasNext(); }
            public Map<BlockPos,BlockState> next() { return iterator.next(); }
        });
    }

    private static void awaitLoadingRequest(ServerPlayer player) {
        // Wait for the observable loading boundary, independent of how many
        // already-loaded slices fit inside one call's processing budget.
        for (int attempt=0; attempt<8 && BuildingEditChunks.activeCount()==0; attempt++) {
            BuildingExternalEdits.tick(player.server);
        }
        check(BuildingEditChunks.activeCount()==1,"missing column gets an asynchronous ticket");
    }

    @GameTest(template="empty", timeoutTicks=1000)
    public static void unloaded_paste_cancel_and_failed_queue_unlock(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var server = level.getServer();
        var root = RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var directory = root.resolve("axiom-loading-" + UUID.randomUUID());
        var editor = new ExternalEditorGameTests.Actor(level);
        editor.admin = true;
        editor.setGameMode(GameType.CREATIVE);
        var viewer = new ExternalEditorGameTests.Actor(level);
        var offline = ExternalEditorGameTests.onlineForTest(server, editor, viewer);
        var near = helper.absolutePos(new BlockPos(2,2,2));
        var remote = near.offset(512,0,0);
        var cancelled = near.offset(1024,0,0);
        var id = UUID.randomUUID().toString();
        var box = new BuildingScene.Box(point(near), point(cancelled.offset(15,3,15)));
        var config = new BuildingScene.Config(id,"Unloaded paste",level.dimension().location().toString(),
                box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var document = JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes")
                .add(new Gson().toJsonTree(config));
        boolean[] cleaned = {false};
        Runnable cleanup = () -> {
            if (cleaned[0]) return;
            cleaned[0] = true;
            offline.run();
            editor.discard();
            viewer.discard();
            BuildingSceneService.start(server,root);
        };
        helper.runAtTickTime(999,cleanup);
        try {
            BuildingSceneService.start(server,directory);
            level.setBlockAndUpdate(near,Blocks.STONE.defaultBlockState());
            check(level.getChunkSource().getChunkNow(remote.getX()>>4,remote.getZ()>>4)==null,"remote fixture starts unloaded");
            BuildingAxiomGameTests.act(editor,"record",id,document);

            // The global limit includes requests from separate jobs. Ticket removal
            // is tested before a tick can finish loading these distant columns.
            try (var first = new BuildingEditChunks(level);
                 var second = new BuildingEditChunks(level);
                 var third = new BuildingEditChunks(level)) {
                check(!first.ready(new ChunkPos(near.offset(2048,0,0))),"first request yields");
                check(!second.ready(new ChunkPos(near.offset(2112,0,0))),"second request yields");
                check(!third.ready(new ChunkPos(near.offset(2176,0,0))),"third request waits for a slot");
                check(BuildingEditChunks.activeCount()==2,"at most two explicit loads are in flight");
            }
            check(BuildingEditChunks.activeCount()==0,"leases released");
            var changes = new LinkedHashMap<BlockPos,BlockState>();
            changes.put(near,Blocks.GLASS.defaultBlockState());
            changes.put(remote,Blocks.GOLD_BLOCK.defaultBlockState());
            changes.put(remote.offset(32,0,0),Blocks.GLASS.defaultBlockState());
            submit(editor,changes);
            awaitLoadingRequest(editor);
            check(BuildingSceneService.visual(editor,near,level.getBlockState(near)).isAir(),"prepared local slice is not a partial commit");
        } catch (Throwable error) {
            cleanup.run();
            throw error;
        }

        helper.startSequence().thenWaitUntil(() -> check(!BuildingExternalEdits.busy(id),"paste preparing"))
                .thenExecute(() -> {
                    try {
                        check(BuildingEditChunks.activeCount()==0,"successful paste releases tickets");
                        check(level.getBlockState(near).is(Blocks.STONE),"original stone retained");
                        check(BuildingSceneService.visual(editor,near,level.getBlockState(near)).is(Blocks.GLASS),"near card cell committed");
                        check(BuildingSceneService.visual(editor,remote,level.getBlockState(remote)).is(Blocks.GOLD_BLOCK),"remote card cell committed");
                        BuildingSceneService.refresh(viewer);
                        check(BuildingSceneService.visual(viewer,near,level.getBlockState(near)).is(Blocks.STONE),"draft remains isolated to its editor");
                        BuildingSceneService.flushPendingSaves();
                        try (var saved = new BuildingSceneStore(directory)) {
                            var data = saved.get(id).draft();
                            check(data.original().size()==3,"only changed coordinates captured");
                            check(data.original().get(point(remote).key()).block().equals(
                                    net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(level.getBlockState(remote))),"remote original captured from loaded world");
                        }
                        check(level.getChunkSource().getChunkNow(cancelled.getX()>>4,cancelled.getZ()>>4)==null,"cancellation fixture starts unloaded");
                        submit(editor,Map.of(cancelled,Blocks.GLASS.defaultBlockState()));
                        awaitLoadingRequest(editor);
                        BuildingAxiomGameTests.act(editor,"resume",id,null);
                        check(BuildingEditChunks.activeCount()==0&&!BuildingExternalEdits.busy(id),"exit immediately releases load and editing lock");
                        check(!BuildingExternalEdits.status(editor).get("blocking").getAsBoolean(),"correction queue is nonblocking");
                        BuildingAxiomGameTests.act(editor,"record",id,document);
                        check(BuildingSceneService.externalRecording(editor),"can re-enter before correction queue drains");
                        for(int n=0;n<8;n++)BuildingExternalEdits.tick(server);
                        check(BuildingExternalEdits.status(editor)==null,"cancelled cursor drains");

                        submit(editor,Map.of(cancelled.offset(64,0,0),Blocks.GLASS.defaultBlockState()));
                        BuildingExternalEdits.tick(server);
                        check(!BuildingExternalEdits.busy(id)&&BuildingEditChunks.activeCount()==0,"out-of-range request fails before loading and unlocks immediately");
                        BuildingAxiomGameTests.act(editor,"preview",id,document);
                        check(!BuildingSceneService.externalRecording(editor),"failed paste cannot prevent switching to view mode");
                        BuildingAxiomGameTests.act(editor,"record",id,document);
                        for(int n=0;n<8;n++)BuildingExternalEdits.tick(server);

                        submit(editor,Map.of(cancelled,Blocks.GLASS.defaultBlockState()));
                        awaitLoadingRequest(editor);
                        editor.admin=false;
                        BuildingExternalEdits.tick(server);
                        check(BuildingEditChunks.activeCount()==0&&!BuildingExternalEdits.busy(id),"permission revocation while loading releases ticket and rejects batch");
                        editor.admin=true;
                        BuildingSceneService.flushPendingSaves();
                        try (var saved = new BuildingSceneStore(directory)) {
                            check(saved.get(id).draft().original().size()==3,"cancelled and rejected batches leave no saved cells");
                        }
                        RealityMod.LOGGER.info("BUILDING_AXIOM_LOADING_PASS unloaded multi-column paste, bounded asynchronous tickets, atomic commit, original snapshot, personal isolation, exit, view switch, permission revocation, nonblocking correction");
                    } catch (Exception error) {
                        throw new RuntimeException(error);
                    } finally {
                        cleanup.run();
                    }
                }).thenSucceed();
    }
}

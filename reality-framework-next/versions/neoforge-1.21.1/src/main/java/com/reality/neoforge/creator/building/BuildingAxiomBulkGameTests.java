package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("reality_axiom_bulk_qa")
@PrefixGameTestTemplate(false)
public final class BuildingAxiomBulkGameTests {
    private static final TicketType<UUID> FIXTURE_TICKET = TicketType.create(
            "reality_axiom_bulk_fixture", Comparator.<UUID>naturalOrder());

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }

    private static BuildingScene.Pos point(BlockPos pos) {
        return new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());
    }

    private static void paste(ServerPlayer editor, String scene, BlockPos origin,
            BlockPos chest, BlockState structure, boolean includeChest) {
        var parts = new ArrayList<Map<BlockPos,BlockState>>();
        for (int section=0; section<2; section++) {
            var cells = new LinkedHashMap<BlockPos,BlockState>();
            for (int x=0; x<16; x++) {
                for (int y=0; y<16; y++) {
                    for (int z=0; z<16; z++) {
                        var pos = origin.offset(section*16+x,y,z);
                        cells.put(pos,includeChest && pos.equals(chest) ? Blocks.CHEST.defaultBlockState() : structure);
                    }
                }
            }
            parts.add(cells);
        }
        var iterator = parts.iterator();
        BuildingExternalEdits.submit(editor,new BuildingExternalEdits.Cursor() {
            public boolean hasNext() { return iterator.hasNext(); }
            public Map<BlockPos,BlockState> next() { return iterator.next(); }
        });
        BuildingAxiomGameTests.drain(editor,scene);
    }

    private static void inventory(ServerLevel level, BlockPos pos, String message) {
        check(level.getBlockEntity(pos) instanceof ChestBlockEntity,message+" installs the real chest");
        var chest = (ChestBlockEntity)level.getBlockEntity(pos);
        check(chest.getItem(0).is(Items.DIAMOND) && chest.getItem(0).getCount()==7,message+" retains the seven diamonds");
        for (int slot=1; slot<chest.getContainerSize(); slot++) {
            check(chest.getItem(slot).isEmpty(),message+" does not duplicate inventory into other slots");
        }
    }

    private static void archivedInventory(ServerLevel level, BlockPos pos) {
        var saved = BuildingNativeBackings.of(level).save(new CompoundTag(),level.registryAccess());
        int count = 0;
        for (var raw : saved.getList("entries",Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag)raw;
            if (entry.getLong("pos")!=pos.asLong()) continue;
            check(!entry.getBoolean("installed"),"hidden backing is uninstalled");
            for (var rawItem : entry.getCompound("data").getList("Items",Tag.TAG_COMPOUND)) {
                var stack = ItemStack.parseOptional(level.registryAccess(),(CompoundTag)rawItem);
                if (stack.is(Items.DIAMOND)) count += stack.getCount();
            }
        }
        check(count==7,"hiding the last card reference archives exactly seven diamonds");
    }

    private static void cachedStructure(ServerPlayer editor, BlockPos origin) {
        check(!BuildingSceneService.cacheLayers(editor,SectionPos.of(origin.offset(16,0,0))).isEmpty(),
                "ordinary section retains cache layers after bulk projection refresh");
    }

    @GameTest(template="empty",timeoutTicks=1200)
    public static void bulk_snapshot_preserves_views_and_shared_inventory(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var server = level.getServer();
        var root = RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var directory = root.resolve("axiom-bulk-"+UUID.randomUUID());
        var editor = new ExternalEditorGameTests.Actor(level);
        editor.admin = true;
        editor.setGameMode(GameType.CREATIVE);
        var viewer = new ExternalEditorGameTests.Actor(level);
        var offline = ExternalEditorGameTests.onlineForTest(server,editor,viewer);
        var anchor = helper.absolutePos(new BlockPos(2,2,2));
        var origin = new BlockPos((anchor.getX()&~15)+64,80,(anchor.getZ()&~15)+64);
        var chestPos = origin.offset(2,2,2);
        var stonePos = origin.offset(20,2,2);
        var chunks = List.of(new ChunkPos(origin),new ChunkPos(origin.offset(16,0,0)));
        var ticketId = UUID.randomUUID();
        var scene = UUID.randomUUID().toString();
        var box = new BuildingScene.Box(point(origin),point(origin.offset(31,15,15)));
        var config = new BuildingScene.Config(scene,"Bulk inventory",level.dimension().location().toString(),
                box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var document = JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes")
                .add(new Gson().toJsonTree(config));
        boolean[] closed = {false};
        Runnable cleanup = () -> {
            if (closed[0]) return;
            closed[0] = true;
            BuildingSceneService.start(server,root);
            for (var chunk : chunks) level.getChunkSource().removeRegionTicket(FIXTURE_TICKET,chunk,0,ticketId);
            offline.run();
            editor.discard();
            viewer.discard();
        };
        helper.runAtTickTime(1199,cleanup);
        try {
            for (var chunk : chunks) {
                level.getChunkSource().addRegionTicket(FIXTURE_TICKET,chunk,0,ticketId);
                level.getChunk(chunk.x,chunk.z);
            }
            level.setBlockAndUpdate(chestPos,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(stonePos,Blocks.STONE.defaultBlockState());
            BuildingSceneService.start(server,directory);
            BuildingAxiomGameTests.act(editor,"record",scene,document);

            paste(editor,scene,origin,chestPos,Blocks.GLASS.defaultBlockState(),true);
            check(BuildingSceneService.visual(editor,stonePos,level.getBlockState(stonePos)).is(Blocks.GLASS),"bulk structure reaches draft editor");
            check(level.getBlockState(stonePos).is(Blocks.STONE),"bulk structure preserves original stone");
            check(level.getBlockEntity(chestPos) instanceof ChestBlockEntity,"bulk native subset installs new chest");
            BuildingSceneService.refresh(viewer);
            check(BuildingSceneService.visual(viewer,stonePos,level.getBlockState(stonePos)).is(Blocks.STONE),"unpublished ordinary structure stays private");
            check(BuildingSceneService.visual(viewer,chestPos,level.getBlockState(chestPos)).isAir(),"unpublished native chest stays hidden from other viewer");
            cachedStructure(editor,origin);
            ((ChestBlockEntity)level.getBlockEntity(chestPos)).setItem(0,new ItemStack(Items.DIAMOND,7));

            paste(editor,scene,origin,chestPos,Blocks.GOLD_BLOCK.defaultBlockState(),false);
            check(BuildingSceneService.visual(editor,chestPos,level.getBlockState(chestPos)).is(Blocks.GOLD_BLOCK),"second bulk snapshot hides the chest");
            check(level.getBlockState(chestPos).isAir(),"removing last functional reference restores original air");
            archivedInventory(level,chestPos);
            check(level.getBlockState(stonePos).is(Blocks.STONE),"second bulk snapshot retains original stone");
            cachedStructure(editor,origin);

            paste(editor,scene,origin,chestPos,Blocks.GLASS.defaultBlockState(),true);
            inventory(level,chestPos,"restoring chest in third bulk snapshot");
            cachedStructure(editor,origin);
            BuildingAxiomGameTests.act(editor,"original",scene,null);
            check(level.getBlockState(chestPos).isAir(),"leaving unapplied draft restores native original");
            check(BuildingSceneService.visual(editor,stonePos,level.getBlockState(stonePos)).is(Blocks.STONE),"original editing exposes original structure");
            archivedInventory(level,chestPos);
            BuildingAxiomGameTests.act(editor,"record",scene,document);
            inventory(level,chestPos,"re-entering draft");
            BuildingAxiomGameTests.act(editor,"publish",scene,document);
        } catch (Throwable error) {
            cleanup.run();
            throw error;
        }

        helper.startSequence().thenWaitUntil(() -> {
            try {
                var status = BuildingAxiomGameTests.act(editor,"read",scene,null);
                check(!status.has("upload"),"waiting for bulk publication");
            } catch (GameTestAssertException waiting) {
                throw waiting;
            } catch (Exception error) {
                cleanup.run();
                throw new RuntimeException(error);
            }
        }).thenExecute(() -> {
            try {
                BuildingSceneService.refresh(viewer);
                check(BuildingSceneService.visual(viewer,stonePos,level.getBlockState(stonePos)).is(Blocks.GLASS),"published bulk snapshot reaches second viewer");
                inventory(level,chestPos,"published chest");
                BuildingAxiomGameTests.act(editor,"withdraw",scene,null);
                check(level.getBlockState(chestPos).isAir() && level.getBlockState(stonePos).is(Blocks.STONE),"withdraw restores original world");
                check(BuildingSceneService.visual(viewer,stonePos,level.getBlockState(stonePos)).is(Blocks.STONE),"withdraw restores second viewer");
                archivedInventory(level,chestPos);
                BuildingAxiomGameTests.act(editor,"record",scene,document);
                inventory(level,chestPos,"re-entering after withdrawal");
                cachedStructure(editor,origin);
                RealityMod.LOGGER.info("BUILDING_AXIOM_BULK_PASS 8192-cell snapshot, cached ordinary section, private and published views, original stone, native chest creation, hide/archive/restore, exit/reentry, withdrawal/reentry, seven diamonds preserved");
            } catch (Exception error) {
                throw new RuntimeException(error);
            } finally {
                cleanup.run();
            }
        }).thenSucceed();
    }
}

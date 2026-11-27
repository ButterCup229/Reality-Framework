package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/** Exercises the native interaction fallback after a shared block returns PASS. */
@GameTestHolder("reality_building_edit_guard_qa")
@PrefixGameTestTemplate(false)
public final class BuildingPlacementGuardGameTests {
    private static void check(boolean value,String message) {
        if(!value)throw new GameTestAssertException(message);
    }

    private static void act(ExternalEditorGameTests.Actor actor,String operation,String id,JsonObject document)throws Exception {
        var body=new JsonObject();
        body.addProperty("operation","read");
        body.addProperty("sceneId",id);
        body.addProperty("expectedRevision",0);
        for(var value:BuildingSceneService.execute(actor,body,null).getAsJsonArray("entries")) {
            var row=value.getAsJsonObject();
            if(row.get("id").getAsString().equals(id))body.addProperty("expectedRevision",row.get("revision").getAsLong());
        }
        body.addProperty("operation",operation);
        if(operation.equals("record"))body.addProperty("cardId","base");
        BuildingSceneService.execute(actor,body,document);
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void native_item_fallback_records_without_changing_original_or_shared_interaction(GameTestHelper helper)throws Exception {
        var level=helper.getLevel();
        var server=level.getServer();
        var mod=RealityMod.getInstance();
        var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var editor=new ExternalEditorGameTests.Actor(level);
        var viewer=new ExternalEditorGameTests.Actor(level);
        editor.admin=true;
        editor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,editor,viewer);
        var head=helper.absolutePos(new BlockPos(2,2,2));
        var target=head.above();
        var chest=head.south(2);
        String id=UUID.randomUUID().toString();
        var box=new BuildingScene.Box(new BuildingScene.Pos(head.getX(),head.getY(),head.getZ()),
                new BuildingScene.Pos(head.getX(),head.getY()+2,chest.getZ()));
        var config=new BuildingScene.Config(id,"Native item fallback",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try {
            BuildingSceneService.start(server,root.resolve("building-edit-guard-"+UUID.randomUUID()));
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(editor.getUUID());
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(viewer.getUUID());
            editor.setPos(head.getX()+2.5,head.getY(),head.getZ()+.5);
            for(var pos:BlockPos.betweenClosed(head.offset(-1,0,-1),chest.offset(2,3,1)))level.setBlock(pos,Blocks.AIR.defaultBlockState(),18);
            level.setBlock(head.below(),Blocks.STONE.defaultBlockState(),18);
            level.setBlock(head,Blocks.PLAYER_HEAD.defaultBlockState(),18);
            level.setBlock(chest,Blocks.CHEST.defaultBlockState(),18);
            var inventory=(ChestBlockEntity)level.getBlockEntity(chest);
            inventory.setItem(0,new ItemStack(Items.DIAMOND,7));
            act(editor,"record",id,document);
            BuildingSceneService.record(editor,head,Blocks.PLAYER_HEAD.defaultBlockState());
            BuildingSceneService.record(editor,chest,Blocks.CHEST.defaultBlockState());
            editor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.GLASS));
            var hit=new BlockHitResult(Vec3.atCenterOf(head).add(0,.5,0),Direction.UP,head,false);
            var placed=editor.gameMode.useItemOn(editor,level,editor.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            check(placed.consumesAction(),"native interaction reaches a successful item placement after skull PASS");
            check(level.getBlockState(target).isAir(),"native original remains air after card placement through shared-block fallback");
            check(BuildingSceneService.visual(editor,target,level.getBlockState(target)).is(Blocks.GLASS),"editor sees the recorded glass immediately");
            BuildingSceneService.refresh(viewer);
            check(BuildingSceneService.visual(viewer,target,level.getBlockState(target)).isAir(),"unpublished card placement stays out of another player's original view");

            var outside=head.east();
            var side=new BlockHitResult(Vec3.atCenterOf(head).add(.5,0,0),Direction.EAST,head,false);
            check(!editor.gameMode.useItemOn(editor,level,editor.getMainHandItem(),InteractionHand.MAIN_HAND,side).consumesAction(),"fallback rejects companion position beyond the card box");
            check(level.getBlockState(outside).isAir(),"rejected outside placement leaves native original untouched");

            var chestHit=new BlockHitResult(Vec3.atCenterOf(chest).add(0,.5,0),Direction.UP,chest,false);
            check(editor.gameMode.useItemOn(editor,level,editor.getMainHandItem(),InteractionHand.MAIN_HAND,chestHit).consumesAction(),"shared chest still consumes its native interaction");
            // FakePlayer does not create a real menu. Its native chest interaction
            // still consumes the action before item fallback can place a block.
            check(level.getBlockState(chest.above()).isAir()&&BuildingSceneService.visual(editor,chest.above(),level.getBlockState(chest.above())).isAir(),"consumed chest interaction does not place another card block");
            check(inventory.getItem(0).getCount()==7,"shared inventory remains intact");

            act(editor,"original",id,document);
            check(BuildingSceneService.visual(editor,target,level.getBlockState(target)).isAir(),"exiting card coverage reveals original air");
            act(editor,"record",id,document);
            check(BuildingSceneService.visual(editor,target,level.getBlockState(target)).is(Blocks.GLASS),"reentering restores the saved card cell");
            BuildingPlacement.destroy(editor,target);
            check(level.getBlockState(target).isAir()&&BuildingSceneService.visual(editor,target,level.getBlockState(target)).isAir(),"recorded destruction changes only the card");
            editor.admin=false;
            check(!editor.gameMode.useItemOn(editor,level,editor.getMainHandItem(),InteractionHand.MAIN_HAND,hit).consumesAction(),"revoked editor permission cannot use the fallback");
            check(level.getBlockState(target).isAir(),"revoked permission cannot write native original");
            editor.admin=true;
            act(editor,"withdraw",id,document);
            check(level.getBlockState(target).isAir()&&level.getBlockEntity(chest)==inventory&&inventory.getItem(0).getCount()==7,"withdraw preserves original structure and native inventory");
            RealityMod.LOGGER.info("BUILDING_EDIT_GUARD_PASS native gameMode entry, shared PASS, original isolation, bounds, chest consume, original/reentry, destroy, permission, withdraw");
            helper.succeed();
        } finally {
            unregister.run();
            editor.discard();
            viewer.discard();
            BuildingSceneService.start(server,root);
        }
    }
}

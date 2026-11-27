package com.reality.neoforge.item.blueprint;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.building.BuildingScene;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.building.BuildingSceneService;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_item_area_qa") @PrefixGameTestTemplate(false)
public final class ItemAreaGameTests {
    private static Runnable cleanup=()->{};
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @AfterBatch(batch="item_area") public static void after(net.minecraft.server.level.ServerLevel level){cleanup.run();cleanup=()->{};}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"areaqa:power","name":"强度","domain":"item","initial":8},{"id":"areaqa:received","name":"次数","domain":"player","initial":0}],
        "canvas":{"boards":[{"id":"area-board","name":"范围方块物品","kind":"item","form":"held","values":{"areaqa:power":8},"nodes":[
        {"id":"root","type":"object","kind":"item","name":"方块物品","props":{"appearance":"minecraft:stone"}},
        {"id":"check","type":"check","name":"数值检查","mode":"all","priority":1,"conditions":[{"source":"self","ref":"areaqa:power","op":">","right":"number","value":1}]},
        {"id":"timer","type":"trigger","name":"范围周期","event":"tick","ticks":1,"itemArea":{"radius":8,"scope":"global","building":"","card":""}},
        {"id":"effect","type":"effect","name":"记录","effect":"add","target":"target","ref":"areaqa:received","value":1}],
        "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"timer","port":"yes"},{"from":"timer","to":"effect","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    private static void building(ExternalEditorGameTests.Actor actor,String operation,String id,JsonObject doc)throws Exception{
        var request=new JsonObject();request.addProperty("operation","read");long revision=0;
        for(var raw:BuildingSceneService.execute(actor,request,null).getAsJsonArray("entries")){var row=raw.getAsJsonObject();if(id.equals(row.get("id").getAsString()))revision=row.get("revision").getAsLong();}
        request.addProperty("operation",operation);request.addProperty("sceneId",id);request.addProperty("cardId","base");request.addProperty("expectedRevision",revision);BuildingSceneService.execute(actor,request,doc);
    }
    @GameTest(template="empty",batch="item_area",timeoutTicks=150)
    public static void closed_chest_radius_values_building_visibility_and_removal(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var bridge=mod.getHolderBridge();
        var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("item-area-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var other=new ExternalEditorGameTests.Actor(level);other.admin=true;other.setGameMode(GameType.CREATIVE);
        var offline=ExternalEditorGameTests.onlineForTest(server,actor,other);
        var pos=helper.absolutePos(new BlockPos(2,2,2));
        cleanup=()->{ItemAreaRuntime.clear();if(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)chest.clearContent();level.removeBlock(pos,false);offline.run();actor.discard();other.discard();CreatorWorkbenchService.start(server,root);BuildingSceneService.start(server,root);};
        CreatorWorkbenchService.start(server,isolated);BuildingSceneService.start(server,isolated);ItemAreaRuntime.clear();
        var doc=document();var product=ExternalContentCompiler.compile(doc,"area-board");CreatorWorkbenchService.publishExternalItem(actor,product.item(),product.definitions());
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());mod.getPlayerStateManager().getPlayerStateService().getOrCreate(other.getUUID());
        var received=VariableId.parse("areaqa:received");bridge.ofPlayer(actor).set(received,0);bridge.ofPlayer(other).set(received,0);
        actor.setPos(pos.getCenter().add(2,0,0));other.setPos(pos.getCenter().add(20,0,0));
        level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());var chest=(ChestBlockEntity)level.getBlockEntity(pos);var stack=BlueprintItem.create(product.item());chest.setItem(3,stack);chest.setChanged();
        double[] before={0,0};
        String scene=UUID.randomUUID().toString();
        helper.startSequence().thenIdle(4).thenExecute(()->{
            check(bridge.ofPlayer(actor).get(received)>0,"closed real chest triggers nearby player");check(bridge.ofPlayer(other).get(received)==0,"outside radius excluded");
            check(actor.containerMenu==actor.inventoryMenu,"container stays closed");
            bridge.ofItemStack(stack).set(VariableId.parse("areaqa:power"),0);before[0]=bridge.ofPlayer(actor).get(received);
        }).thenIdle(3).thenExecute(()->{
            check(bridge.ofPlayer(actor).get(received)==before[0],"live item value gates effects while inside chest");
            bridge.ofItemStack(stack).set(VariableId.parse("areaqa:power"),8);other.setPos(pos.getCenter().add(-2,0,0));
            var point=new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());
            var config=new BuildingScene.Config(scene,"hidden chest",level.dimension().location().toString(),new BuildingScene.Box(point,point),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var buildingDoc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();buildingDoc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
            try{building(actor,"publish",scene,buildingDoc);}catch(Exception failure){throw new RuntimeException(failure);}
            BuildingSceneService.refresh(actor);BuildingSceneService.refresh(other);check(!BuildingSceneService.nativeVisible(actor,pos),"building hides original chest");
            before[0]=bridge.ofPlayer(actor).get(received);before[1]=bridge.ofPlayer(other).get(received);
        }).thenIdle(4).thenExecute(()->{
            check(bridge.ofPlayer(actor).get(received)>before[0]&&bridge.ofPlayer(other).get(received)>before[1],"global radius includes hidden original storage for both players");
            var area=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("itemArea");
            area.addProperty("scope","building");area.addProperty("building",scene);area.addProperty("card","base");
            var changed=ExternalContentCompiler.compile(doc,"area-board");CreatorWorkbenchService.publishExternalItem(actor,changed.item(),changed.definitions());
            try{building(actor,"original",scene,null);}catch(Exception failure){throw new RuntimeException(failure);}
            before[0]=bridge.ofPlayer(actor).get(received);before[1]=bridge.ofPlayer(other).get(received);
        }).thenIdle(4).thenExecute(()->{
            check(bridge.ofPlayer(actor).get(received)==before[0],"original-mode player excluded from associated building card");
            check(bridge.ofPlayer(other).get(received)>before[1],"other player remains in associated card audience");
            before[0]=bridge.ofPlayer(actor).get(received);before[1]=bridge.ofPlayer(other).get(received);
            // Move the very same stack object. Identity-based indexing must retire the old slot.
            chest.setItem(3,ItemStack.EMPTY);chest.setItem(4,stack);chest.setChanged();
        }).thenIdle(3).thenExecute(()->{
            check(bridge.ofPlayer(other).get(received)>before[1],"same stack moved to another slot is rediscovered");
            before[0]=bridge.ofPlayer(actor).get(received);before[1]=bridge.ofPlayer(other).get(received);
            chest.setItem(4,ItemStack.EMPTY);chest.setChanged();
        }).thenIdle(3).thenExecute(()->{
            check(bridge.ofPlayer(actor).get(received)==before[0]&&bridge.ofPlayer(other).get(received)==before[1],"removal stops both players without stale sources");
            check(level.getBlockEntity(pos)==chest,"same physical chest retained");
            RealityMod.LOGGER.info("ITEM_AREA_NATIVE_PASS closed chest, editable radius, per-item numeric gate, two recipients, hidden building source, per-player building selection, same-stack slot transfer, removal, physical inventory preserved");
        }).thenSucceed();
    }
    private ItemAreaGameTests(){}
}

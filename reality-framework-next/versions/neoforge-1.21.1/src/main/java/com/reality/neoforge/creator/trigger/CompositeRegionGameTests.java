package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Real server ticks, journaled world changes and two independently tracked online players. */
@GameTestHolder("reality_trigger_regions_qa") @PrefixGameTestTemplate(false)
public final class CompositeRegionGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(BlockPos p){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[
           {"id":"compositeqa:entered","domain":"world","initial":0},{"id":"compositeqa:exited","domain":"world","initial":0},
           {"id":"compositeqa:input","domain":"world","initial":0},{"id":"compositeqa:fired","domain":"player","initial":0}],
           "canvas":{"boards":[{"id":"regions","name":"多范围与组合测试","scope":"event","nodes":[
            {"id":"root","type":"object","kind":"world","props":{}},
            {"id":"enter","type":"trigger","event":"enter_range"},
            {"id":"leave","type":"trigger","event":"leave_range"},
            {"id":"clock","type":"trigger","event":"change","events":["change","tick"],"eventMode":"all","ticks":10,"watchMode":"selected","watches":[{"source":"world","ref":"compositeqa:input"}]},
            {"id":"in","type":"effect","effect":"add","target":"world","ref":"compositeqa:entered","value":1},
            {"id":"out","type":"effect","effect":"add","target":"world","ref":"compositeqa:exited","value":1},
            {"id":"done","type":"effect","effect":"add","target":"actor","ref":"compositeqa:fired","value":1}],
           "edges":[{"from":"root","to":"enter","port":"next"},{"from":"root","to":"leave","port":"next"},{"from":"root","to":"clock","port":"next"},
            {"from":"enter","to":"in","port":"next"},{"from":"leave","to":"out","port":"next"},{"from":"clock","to":"done","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var r=new JsonObject();r.addProperty("subject","actor");r.addProperty("origin","fixed");r.addProperty("shape","boxes");r.addProperty("dimension","minecraft:overworld");r.addProperty("boxMode","any");
        addBox(r,p,4,2,0,0);var more=new JsonArray();var second=new JsonObject();addBox(second,p,2,0,4,6);more.add(second);r.add("boxes",more);
        var nodes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
        for(int i=1;i<=2;i++){var mount=new JsonObject();var range=new JsonObject();range.addProperty("enabled",true);range.addProperty("mode",i==1?"enter":"leave");range.add("region",r.deepCopy());mount.add("range",range);nodes.get(i).getAsJsonObject().add("mounts",mount);}
        return doc;
    }
    private static void addBox(JsonObject box,BlockPos p,int ax,int az,int bx,int bz){box.addProperty("minX",p.getX()+ax);box.addProperty("minY",p.getY()+3);box.addProperty("minZ",p.getZ()+az);box.addProperty("maxX",p.getX()+bx);box.addProperty("maxY",p.getY()-2);box.addProperty("maxZ",p.getZ()+bz);}
    @GameTest(template="empty",batch="composite_region",timeoutTicks=70)
    public static void union_crossings_and_change_plus_clock_use_one_source_per_player(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,data.resolve("composite-regions-"+UUID.randomUUID()));var p=h.absolutePos(new BlockPos(2,2,2));
            for(var player:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());player.setPos(p.getX()-2,p.getY(),p.getZ());}
            ExternalRuleService.publish(a,document(p),"regions");var world=mod.getHolderBridge().ofLevel(level);var entered=VariableId.parse("compositeqa:entered");var exited=VariableId.parse("compositeqa:exited");var input=VariableId.parse("compositeqa:input");var fired=VariableId.parse("compositeqa:fired");
            for(var id:List.of(entered,exited,input))world.set(id,0);for(var player:List.of(a,b))mod.getHolderBridge().ofPlayer(player).set(fired,0);
            h.runAfterDelay(4,()->{for(var player:List.of(a,b))player.setPos(p.getX()+1,p.getY(),p.getZ()+1);world.add(input,1);});
            h.runAfterDelay(8,()->{for(var player:List.of(a,b))player.setPos(p.getX()+3,p.getY(),p.getZ()+1);});
            h.runAfterDelay(12,()->{for(var player:List.of(a,b))player.setPos(p.getX()+3,p.getY(),p.getZ()+5);});
            h.runAfterDelay(16,()->{check(world.get(entered)==2&&world.get(exited)==0,"overlap and internal union movement must not repeat crossings");for(var player:List.of(a,b))player.setPos(p.getX()+1,p.getY(),p.getZ()+5);});
            h.runAfterDelay(31,()->{try{
                check(world.get(entered)==2&&world.get(exited)==2,"one enter/leave per player for whole union");
                for(var player:List.of(a,b))check(mod.getHolderBridge().ofPlayer(player).get(fired)==1,"change and periodic ALL must fire exactly once per player");
                RealityMod.LOGGER.info("COMPOSITE_REGION_NATIVE_PASS union overlap/internal travel, reversed corners, outside hole, per-player crossings, real world change plus periodic ALL");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

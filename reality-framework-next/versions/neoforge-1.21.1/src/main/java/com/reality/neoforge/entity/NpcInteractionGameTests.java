package com.reality.neoforge.entity;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("reality_building_multi_qa") @PrefixGameTestTemplate(false)
public final class NpcInteractionGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(String board){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"npc:permit","domain":"player","initial":0}],"canvas":{"boards":[
          {"id":"npc","name":"NPC","values":{},"nodes":[{"id":"body","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},
          {"id":"relation","type":"function","ability":"attitude","parentId":"body","params":{"attitude":"neutral"}},
          {"id":"motion","type":"function","ability":"entity_ai","parentId":"body","params":{"aiMode":"patrol","route":"0 0 0; 4 0 0"}},
          {"id":"dialog","type":"function","ability":"npc_dialog","parentId":"body","params":{"greeting":"欢迎"},"npcChoices":[{"label":"消息","reply":"已收到","gate":{"ref":"npc:permit","op":"has"}}]},
          {"id":"trade","type":"function","ability":"npc_trade","parentId":"body","npcOffers":[{"cost":"minecraft:emerald","costCount":2,"result":"minecraft:bread","resultCount":3,"gate":{"ref":"npc:permit","op":"has"}}]}],
          "edges":[{"from":"body","to":"relation","port":"next","mount":true},{"from":"body","to":"motion","port":"next","mount":true},{"from":"body","to":"dialog","port":"next","mount":true},{"from":"body","to":"trade","port":"next","mount":true}]}]}}}}
          """).getAsJsonObject();board(doc).addProperty("id",board);return doc;
    }
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    @GameTest(template="empty",batch="npc_interaction",timeoutTicks=140)
    public static void real_mob_routes_attitudes_dialog_and_atomic_trades(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);
        a.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a,b);var pig=new Pig(EntityType.PIG,level);
        String key=UUID.randomUUID().toString();var doc=document(key);var nodes=board(doc).getAsJsonArray("nodes");
        try{
            CreatorWorkbenchService.start(server,original.resolve(key));
            for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.setGameMode(GameType.SURVIVAL);}
            ExternalContentDelivery.publish(a,doc,key);
            var base=h.absolutePos(new BlockPos(1,1,1));
            for(int x=-3;x<=6;x++)for(int z=-2;z<=2;z++)level.setBlockAndUpdate(base.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            pig.moveTo(base.getBottomCenter());pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,CreatorWorkbenchService.contentId(key));
            check(level.addFreshEntity(pig),"spawn real NPC");pig.move(MoverType.SELF,new net.minecraft.world.phys.Vec3(0,-.1,0));
            a.moveTo(base.east().getBottomCenter());b.moveTo(base.west().getBottomCenter());level.addNewPlayer(a);level.addNewPlayer(b);
            var goal=new NpcRouteGoal(pig);check(goal.canUse(),"patrol uses loaded blueprint");goal.start();goal.tick();pig.tickCount+=12;goal.tick();
            check(pig.getNavigation().getPath()!=null&&pig.getPersistentData().getCompound("reality:npc_route").getInt("next")==1,"second route point is navigated");
            pig.setTarget(a);check(pig.getTarget()==null,"neutral NPC does not initiate combat");
            check(pig.hurt(pig.damageSources().playerAttack(a),1),"attacker deals actual damage");pig.setTarget(a);
            check(pig.getTarget()==a&&!goal.canContinueToUse(),"retaliates against actual attacker and interrupts patrol");pig.setTarget(b);
            check(pig.getTarget()==null,"neutral never blames another player");goal.stop();
            var motion=nodes.get(2).getAsJsonObject().getAsJsonObject("params");motion.addProperty("aiMode","guard");motion.addProperty("aiRange",5);
            var relation=nodes.get(1).getAsJsonObject().getAsJsonObject("params");relation.addProperty("attitude","friendly");ExternalContentDelivery.publish(a,doc,key);
            pig.setTarget(a);check(pig.getTarget()==null,"friendly refuses even previous attacker");pig.moveTo(base.east(4).getBottomCenter());pig.tickCount+=12;
            check(goal.canUse(),"guard can resume after combat");goal.start();goal.tick();check(pig.getNavigation().getPath()!=null&&pig.getNavigation().getPath().getTarget().equals(base),"guard returns to original anchor");goal.stop();pig.moveTo(base.getBottomCenter());
            relation.addProperty("attitude","hostile");motion.addProperty("targetPolicy","lowest_health");ExternalContentDelivery.publish(a,doc,key);b.setHealth(4);pig.tickCount+=12;
            var hunt=new EntityAttitudeHooks.PerPlayerHostileGoal(pig);check(hunt.canUse(),"hostile finds eligible players");hunt.start();check(pig.getTarget()==b,"lowest-health target wins");hunt.stop();
            motion.addProperty("targetPolicy","player");motion.addProperty("targetPlayer",a.getUUID().toString());ExternalContentDelivery.publish(a,doc,key);
            pig.setTarget(b);check(pig.getTarget()==null,"native targeting honours pinned identity");pig.tickCount+=12;
            check(hunt.canUse(),"pinned target in range");hunt.start();check(pig.getTarget()==a,"named target wins despite other player's lower health");hunt.stop();
            var permit=VariableId.parse("npc:permit");var holder=mod.getHolderBridge().ofPlayer(a);holder.set(permit,0);
            var token=NpcInteractionRuntime.open(pig,a);check(token!=null&&!NpcInteractionRuntime.choose(b,token,0),"second player cannot select first player's private option");
            check(NpcInteractionRuntime.choose(a,token,0),"zero-valued bound player sees dialogue");
            var invisible=NpcInteractionRuntime.open(pig,b);check(!NpcInteractionRuntime.choose(b,invisible,1),"unbound player cannot select trade");
            var inv=a.getInventory();inv.clearContent();inv.items.set(1,new ItemStack(Items.EMERALD,2));token=NpcInteractionRuntime.open(pig,a);holder.removeExplicit(permit);
            check(!NpcInteractionRuntime.choose(a,token,1)&&inv.countItem(Items.EMERALD)==2,"condition checked again before payment");
            holder.set(permit,0);token=NpcInteractionRuntime.open(pig,a);check(NpcInteractionRuntime.choose(a,token,1),"trade commits");
            check(inv.countItem(Items.EMERALD)==0&&inv.countItem(Items.BREAD)==3&&!NpcInteractionRuntime.choose(a,token,1),"payment and result exactly once");
            for(int i=0;i<inv.items.size();i++)inv.items.set(i,new ItemStack(Items.STONE,64));inv.items.set(1,new ItemStack(Items.EMERALD,3));
            token=NpcInteractionRuntime.open(pig,a);check(!NpcInteractionRuntime.choose(a,token,1)&&inv.countItem(Items.EMERALD)==3,"full inventory loses nothing");
            token=NpcInteractionRuntime.open(pig,a);a.moveTo(base.east(15).getBottomCenter());check(!NpcInteractionRuntime.choose(a,token,0),"walking away closes authority");
            h.succeed();
        }finally{
            pig.discard();for(var p:List.of(a,b))level.removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);
            offline.run();CreatorWorkbenchService.start(server,original);
        }
    }
}

package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_player_identity_qa") @PrefixGameTestTemplate(false)
public final class PlayerIdentityGameTests {
    private static void check(boolean value,String why){if(!value)throw new GameTestAssertException(why);}
    private static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    @GameTest(template="empty",batch="player_identity_observer",timeoutTicks=100)
    public static void observers_own_value_selects_targets_fixed_skin_and_revokes_without_retargeting(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("observer-skin-qa-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(h.getLevel());var b=new ExternalEditorGameTests.Actor(h.getLevel());var c=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b,c);
        try{
            CreatorWorkbenchService.start(server,data);
            var d=ExternalPlayerViewGameTests.document();node(d,"root").addProperty("playerId",b.getStringUUID());
            board(d).getAsJsonArray("nodes").asList().removeIf(raw->!Set.of("root","observer","low").contains(raw.getAsJsonObject().get("id").getAsString()));
            node(d,"observer").getAsJsonArray("conditions").remove(1);
            var skin=node(d,"low");skin.addProperty("effect","appearance");skin.addProperty("skinSource","fixed_player");skin.addProperty("skinPlayer",c.getStringUUID());
            board(d).add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"observer\",\"port\":\"next\"},{\"from\":\"observer\",\"to\":\"low\",\"port\":\"yes\"}]"));
            String rule=ExternalRuleService.publish(a,d,"player-view-qa").get("id").getAsString();
            var sight=VariableId.parse("playerviewqa:sight");
            for(var p:List.of(a,b,c)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());mod.getHolderBridge().ofPlayer(p).set(sight,p==a?1:0);}
            var aId=a.getUUID();var bId=b.getUUID();var cId=c.getUUID();
            check(PlayerViewTracker.project(a,b).stream().anyMatch(e->e.skinPlayer().equals(c.getStringUUID())),"A's own value lets A see C's skin on B");
            check(PlayerViewTracker.project(c,b).isEmpty()&&PlayerViewTracker.project(b,b).isEmpty(),"other observers see original B; they do not borrow A's value");
            check(PlayerViewTracker.project(a,a).isEmpty()&&PlayerViewTracker.project(a,c).isEmpty(),"target lock never applies B's skin to A or C");
            mod.getHolderBridge().ofPlayer(a).set(sight,0);
            check(PlayerViewTracker.project(a,b).isEmpty(),"losing A's value immediately retracts B's skin");
            mod.getHolderBridge().ofPlayer(c).set(sight,1);
            check(PlayerViewTracker.project(c,b).stream().anyMatch(e->e.skinPlayer().equals(c.getStringUUID())),"C qualifies independently, even when the source skin is C");
            PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(c));
            CreatorWorkbenchService.start(server,data);
            check(PlayerViewTracker.project(a,b).isEmpty()&&!PlayerViewTracker.project(c,b).isEmpty(),"reload/recreated observer tracking preserves pair isolation");
            ExternalRuleService.setEnabled("external:"+rule,false);
            check(PlayerViewTracker.project(c,b).isEmpty(),"stop removes fixed skin");
            check(a.getUUID().equals(aId)&&b.getUUID().equals(bId)&&c.getUUID().equals(cId),"no account identity was changed");
            check(PlayerDisplayEvents.outputs(a).isEmpty()&&PlayerDisplayEvents.outputs(b).isEmpty()&&PlayerDisplayEvents.outputs(c).isEmpty(),"read-only conditional skins create no permanent event residue");
            RealityMod.LOGGER.info("PLAYER_OBSERVER_FIXED_SKIN_PASS A value, B target lock, C native skin, independent observers, condition loss, reload and stop");h.succeed();
        }finally{for(var p:List.of(a,b,c)){PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(p));p.discard();}offline.run();CreatorWorkbenchService.start(server,original);}
    }
    @GameTest(template="empty",batch="player_identity",timeoutTicks=100)
    public static void personal_actions_views_controls_reload_and_payload(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("identity-qa-"+UUID.randomUUID());
        var observer=new ExternalEditorGameTests.Actor(h.getLevel());var x=new ExternalEditorGameTests.Actor(h.getLevel());var y=new ExternalEditorGameTests.Actor(h.getLevel());observer.admin=true;
        var offline=ExternalEditorGameTests.onlineForTest(server,observer,x,y);
        try{
            CreatorWorkbenchService.start(server,data);var d=ExternalPlayerMixedGameTests.document();node(d,"root").addProperty("playerId",x.getStringUUID());
            var skin=node(d,"skin");skin.addProperty("skinSource","fixed_player");skin.addProperty("skinPlayer",y.getStringUUID());
            board(d).getAsJsonArray("nodes").add(JsonParser.parseString("""
                {"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"jump","behaviorDecision":"deny"}
                """));board(d).getAsJsonArray("edges").add(JsonParser.parseString("""
                {"from":"root","to":"deny","port":"next"}
                """));
            String id=ExternalRuleService.publish(observer,d,"player-view-qa").get("id").getAsString();
            var san=VariableId.parse("playerviewqa:san");var sight=VariableId.parse("playerviewqa:sight");
            for(var p:List.of(observer,x,y)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());mod.getHolderBridge().ofPlayer(p).set(san,20);mod.getHolderBridge().ofPlayer(p).set(sight,1);}
            check(!PlayerViewTracker.project(observer,x).isEmpty()&&PlayerViewTracker.project(observer,y).isEmpty(),"views lock TARGET, not observer");
            for(var p:List.of(x,y)){var stack=new ItemStack(Items.SNOWBALL);p.setItemInHand(InteractionHand.MAIN_HAND,stack);check(p.gameMode.useItem(p,h.getLevel(),stack,InteractionHand.MAIN_HAND).consumesAction(),"native use");}
            check(mod.getHolderBridge().ofPlayer(x).get(san)==21&&mod.getHolderBridge().ofPlayer(y).get(san)==20,"only X gets personal numeric effect");
            var entries=PlayerViewTracker.project(observer,x);
            check(entries.stream().anyMatch(e->e.kind().equals("skin")&&e.skinPlayer().equals(y.getStringUUID())),"X displays Y profile, not random or X identity");
            check(!PlayerBehaviorEvents.allows(x,CanvasPlayerBehavior.Action.JUMP)&&PlayerBehaviorEvents.allows(y,CanvasPlayerBehavior.Action.JUMP),"only X behavior locked");
            var packet=new ClientboundPlayerViewPayload(h.getLevel().dimension().location(),x.getUUID(),false,entries);
            var buffer=new FriendlyByteBuf(Unpooled.buffer());try{ClientboundPlayerViewPayload.STREAM_CODEC.encode(buffer,packet);check(packet.equals(ClientboundPlayerViewPayload.STREAM_CODEC.decode(buffer))&&buffer.readableBytes()==0,"fixed skin packet round trip");}finally{buffer.release();}
            CreatorWorkbenchService.start(server,data);check(PlayerViewTracker.project(observer,y).isEmpty(),"target retained after reload");
            ExternalRuleService.setEnabled("external:"+id,false);check(PlayerViewTracker.project(observer,x).isEmpty()&&PlayerBehaviorEvents.allows(x,CanvasPlayerBehavior.Action.JUMP),"disable restores original view and controls");
            ExternalRuleService.setEnabled("external:"+id,true);check(PlayerViewTracker.project(observer,y).isEmpty(),"reenable retains identity");
            node(d,"root").addProperty("playerId","");ExternalRuleService.publish(observer,d,"player-view-qa");
            check(!PlayerViewTracker.project(observer,y).isEmpty()&&!PlayerBehaviorEvents.allows(y,CanvasPlayerBehavior.Action.JUMP),"clearing lock includes Y");
            RealityMod.LOGGER.info("PLAYER_IDENTITY_NATIVE_PASS actual use X-only, separate viewer/target, fixed Y payload, behavior isolation, reload, toggle, clear");h.succeed();
        }finally{for(var p:List.of(observer,x,y)){PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(p));p.discard();}offline.run();CreatorWorkbenchService.start(server,original);}
    }
}

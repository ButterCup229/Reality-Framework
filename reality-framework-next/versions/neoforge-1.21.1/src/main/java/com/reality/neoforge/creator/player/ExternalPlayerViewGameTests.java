package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

/** Real server publishing/projection checks; does not substitute for client visual acceptance. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalPlayerViewGameTests {
    private static final VariableId SIGHT=VariableId.parse("playerviewqa:sight"),SAN=VariableId.parse("playerviewqa:san");
    private static final String BOARD="player-view-qa";
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}

    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[
          {"id":"playerviewqa:sight","name":"观察能力","domain":"player","initial":0},
          {"id":"playerviewqa:san","name":"理智","domain":"player","initial":50}],
          "canvas":{"boards":[{"id":"player-view-qa","name":"玩家条件显示验证","enabled":true,"nodes":[
            {"id":"root","type":"object","kind":"player"},
            {"id":"observer","type":"check","mode":"all","priority":1,"conditions":[
              {"source":"observer","ref":"playerviewqa:sight","op":">","right":"number","value":0},
              {"source":"target","ref":"playerviewqa:san","op":"has","right":"number","value":0}]},
            {"id":"san","type":"check","mode":"all","priority":2,"conditions":[
              {"source":"target","ref":"playerviewqa:san","op":"<","right":"number","value":30}]},
            {"id":"low","type":"effect","effect":"glow","target":"target","color":"#ff0000","range":"loaded","requireSight":false},
            {"id":"high","type":"effect","effect":"glow","target":"target","color":"#00aaff","range":"loaded","requireSight":false},
            {"id":"value","type":"effect","effect":"value","target":"target","ref":"playerviewqa:san","color":"#ffffff","range":"loaded","requireSight":false}],
            "edges":[{"from":"root","to":"observer","port":"next"},
              {"from":"observer","to":"san","port":"yes"},{"from":"observer","to":"value","port":"yes"},
              {"from":"san","to":"low","port":"yes"},{"from":"san","to":"high","port":"no"}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static void visibility(JsonObject doc,String range,double distance,boolean sight){
        for(var raw:board(doc).getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(!n.get("type").getAsString().equals("effect"))continue;n.addProperty("range",range);n.addProperty("distance",distance);n.addProperty("requireSight",sight);}
    }
    private static ClientboundPlayerViewPayload.Entry entry(List<ClientboundPlayerViewPayload.Entry> entries,String kind){return entries.stream().filter(e->e.kind().equals(kind)).findFirst().orElseThrow(()->new GameTestAssertException("Missing "+kind+" output"));}
    private static void shown(List<ClientboundPlayerViewPayload.Entry> entries,int color,double san){
        check(entries.size()==2,"exactly the authored glow and value leave the server");
        check(entry(entries,"glow").color()==color&&entry(entries,"value").value()==san,"target SAN selects color and displayed number");
        check(entry(entries,"value").key().equals("value:"+SAN)&&entry(entries,"value").label().equals("理智"),"only explicit target variable is exposed with its authored label");
    }
    private static final class Fixture implements AutoCloseable {
        final net.minecraft.server.level.ServerLevel level;
        final RealityMod mod=RealityMod.getInstance();
        final ExternalEditorGameTests.Actor a,b,c,unbound;
        final Path data,isolated;
        final Runnable offline;
        final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
        Fixture(GameTestHelper h)throws Exception{
            level=h.getLevel();data=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();isolated=data.resolve("player-view-"+UUID.randomUUID());
            a=new ExternalEditorGameTests.Actor(level);a.admin=true;b=new ExternalEditorGameTests.Actor(level);c=new ExternalEditorGameTests.Actor(level);unbound=new ExternalEditorGameTests.Actor(level);
            offline=ExternalEditorGameTests.onlineForTest(level.getServer(),a,b,c,unbound);ExternalRuleService.start(level.getServer(),isolated);
            for(var p:List.of(a,b,c,unbound))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var origin=h.absolutePos(new BlockPos(1,2,1));a.setPos(origin.getX()+.5,origin.getY(),origin.getZ()+.5);b.setPos(a.getX()+4,a.getY(),a.getZ());c.setPos(a.getX()+5,a.getY(),a.getZ());unbound.setPos(a.getX()+6,a.getY(),a.getZ());
        }
        String publish(JsonObject doc)throws Exception{return ExternalRuleService.publish(a,doc,BOARD).get("id").getAsString();}
        void values(ServerPlayer p,double sight,double san){var holder=mod.getHolderBridge().ofPlayer(p);holder.set(SIGHT,sight);holder.set(SAN,san);}
        void block(BlockPos pos,BlockState state){blocks.putIfAbsent(pos.immutable(),level.getBlockState(pos));level.setBlockAndUpdate(pos,state);}
        @Override public void close(){
            blocks.forEach(level::setBlockAndUpdate);
            for(var p:List.of(a,b,c,unbound)){PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(p));p.discard();}
            offline.run();ExternalRuleService.start(level.getServer(),data);
        }
    }

    @GameTest(template="empty",batch="external_player_view_projection",timeoutTicks=40)
    public static void observer_target_isolation_revocation_reload_and_idle_cache(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=document();String id=f.publish(doc);f.values(f.a,1,99);f.values(f.b,0,20);f.values(f.c,0,50);
            shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);shown(PlayerViewTracker.project(f.a,f.c),0x00aaff,50);
            check(PlayerViewTracker.project(f.b,f.a).isEmpty()&&PlayerViewTracker.project(f.b,f.c).isEmpty(),"B cannot borrow A's observer capability or target's values");
            var absent=f.mod.getHolderBridge().ofPlayer(f.unbound);check(absent.getRaw(SIGHT).isEmpty()&&absent.getRaw(SAN).isEmpty(),"unbound player begins without authored bindings");
            check(PlayerViewTracker.project(f.a,f.unbound).isEmpty()&&PlayerViewTracker.project(f.unbound,f.b).isEmpty(),"missing target and observer inputs never choose a default branch");
            check(absent.getRaw(SIGHT).isEmpty()&&absent.getRaw(SAN).isEmpty(),"display evaluation never grants a missing variable");

            PlayerViewTracker.project(f.a,f.b);long evaluations=PlayerViewTracker.evaluations();
            for(int i=0;i<1000;i++)shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);
            check(PlayerViewTracker.evaluations()==evaluations,"1000 unchanged pair reads reuse the compiled result");
            f.mod.getHolderBridge().ofPlayer(f.b).set(SAN,50);shown(PlayerViewTracker.project(f.a,f.b),0x00aaff,50);
            f.mod.getHolderBridge().ofPlayer(f.a).set(SIGHT,0);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"losing observer condition revokes prior display immediately");
            f.mod.getHolderBridge().ofPlayer(f.a).removeExplicit(SIGHT);check(PlayerViewTracker.project(f.a,f.b).isEmpty()&&f.mod.getHolderBridge().ofPlayer(f.a).getRaw(SIGHT).isEmpty(),"removed capability stays absent after projection");
            f.mod.getHolderBridge().ofPlayer(f.a).set(SIGHT,1);shown(PlayerViewTracker.project(f.a,f.b),0x00aaff,50);

            ExternalRuleService.setEnabled("external:"+id,false);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"disabled rule retracts cached display");
            ExternalRuleService.start(f.level.getServer(),f.isolated);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"disabled setting survives rule store reload");
            ExternalRuleService.setEnabled("external:"+id,true);shown(PlayerViewTracker.project(f.a,f.b),0x00aaff,50);
            ExternalRuleService.start(f.level.getServer(),f.isolated);shown(PlayerViewTracker.project(f.a,f.b),0x00aaff,50);
            check(f.mod.getHolderBridge().ofPlayer(f.a).getRaw(SAN).orElseThrow()==99&&f.mod.getHolderBridge().ofPlayer(f.b).getRaw(SAN).orElseThrow()==50,"view rules never write either player's numbers");
            RealityMod.LOGGER.info("EXTERNAL_PLAYER_VIEW_PROJECTION_PASS publish, observer/target isolation, SAN colors and values, missing binding safety, revocation, enable/disable reload and 1000 memoized reads");h.succeed();
        }
    }

    @GameTest(template="empty",batch="external_player_view_visibility",timeoutTicks=40)
    public static void authored_distance_and_native_wall_occlusion_are_independent(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=document();visibility(doc,"distance",4,false);f.publish(doc);f.values(f.a,1,99);f.values(f.b,0,20);
            shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);long evaluations=PlayerViewTracker.evaluations();
            f.b.setPos(f.a.getX()+4.25,f.a.getY(),f.a.getZ());check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"distance just outside the authored boundary is hidden");
            check(PlayerViewTracker.evaluations()==evaluations,"movement through display distance doesn't re-evaluate a position-independent graph");
            f.b.setPos(f.a.getX()+4,f.a.getY(),f.a.getZ());shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);

            var middle=BlockPos.containing(f.a.getX()+2,f.a.getY(),f.a.getZ());
            for(int y=0;y<3;y++)for(int z=-1;z<=1;z++)f.block(middle.offset(0,y,z),Blocks.STONE.defaultBlockState());
            check(!f.a.hasLineOfSight(f.b),"real solid wall occludes the target ray");
            shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);
            visibility(doc,"distance",4,true);f.publish(doc);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"requireSight enables native wall occlusion without changing distance");
            for(int y=0;y<3;y++)for(int z=-1;z<=1;z++)f.block(middle.offset(0,y,z),Blocks.AIR.defaultBlockState());
            check(f.a.hasLineOfSight(f.b),"removing the real wall restores sight");var visible=PlayerViewTracker.project(f.a,f.b);shown(visible,0xff0000,20);
            check(visible.stream().allMatch(e->e.requireSight()&&e.range().equals("distance")&&e.distance()==4),"authored visibility options remain in projection payload");

            visibility(doc,"loaded",1,false);f.publish(doc);shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);
            check(PlayerViewTracker.project(f.a,f.b).stream().allMatch(e->e.range().equals("loaded")&&!e.requireSight()),"loaded mode doesn't accidentally inherit distance or occlusion gates");
            visibility(doc,"view",1,true);f.publish(doc);shown(PlayerViewTracker.project(f.a,f.b),0xff0000,20);
            check(PlayerViewTracker.project(f.a,f.b).stream().allMatch(e->e.range().equals("view")&&e.requireSight()),"view mode and independently authored sight gate reach the client; camera clipping remains client responsibility");
            RealityMod.LOGGER.info("EXTERNAL_PLAYER_VIEW_VISIBILITY_PASS exact distance boundary, cached movement, real wall ray, configurable occlusion and view/loaded metadata; no client camera claim");h.succeed();
        }
    }

    private static JsonObject skinDocument(){
        var doc=document();
        for(var raw:board(doc).getAsJsonArray("nodes")){
            var node=raw.getAsJsonObject();if(!Set.of("low","high").contains(node.get("id").getAsString()))continue;
            node.addProperty("effect","appearance");node.addProperty("skinSource","online_random");
            node.addProperty("skinExcludeSelf",true);node.addProperty("skinAvoidRepeat",true);node.addProperty("skinFallback","keep");
        }
        return doc;
    }
    private static UUID skin(ServerPlayer observer,ServerPlayer target){
        var selected=entry(PlayerViewTracker.project(observer,target),"skin");
        check(selected.enabled()&&selected.skinSource()!=null,"eligible pair receives an enabled concrete skin source");
        check(!selected.skinSource().equals(target.getUUID()),"excludeSelf excludes the target's own skin");return selected.skinSource();
    }

    @GameTest(template="empty",batch="external_player_skin_entry",timeoutTicks=40)
    public static void online_skin_same_policy_cards_reenter_once_and_keep_avoid_repeat_across_toggle_reload(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            String rule=f.publish(skinDocument());f.values(f.a,1,99);f.values(f.b,0,20);f.values(f.c,0,50);
            UUID low=skin(f.a,f.b);long evaluations=PlayerViewTracker.evaluations();
            for(int i=0;i<1000;i++)check(skin(f.a,f.b).equals(low),"unchanged projection never rerolls the online skin");
            check(PlayerViewTracker.evaluations()==evaluations,"1000 unchanged skin reads reuse the condition result");
            f.mod.getHolderBridge().ofPlayer(f.b).set(SAN,50);UUID high=skin(f.a,f.b);
            check(!high.equals(low),"switching to another effect card with identical policy is a new entry and avoids last source");
            f.mod.getHolderBridge().ofPlayer(f.b).set(SAN,20);UUID returned=skin(f.a,f.b);
            check(!returned.equals(high),"returning to the earlier card is also a new entry");
            f.mod.getHolderBridge().ofPlayer(f.a).set(SIGHT,0);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"condition loss revokes the skin projection");
            f.mod.getHolderBridge().ofPlayer(f.a).set(SIGHT,1);UUID reentered=skin(f.a,f.b);check(!reentered.equals(returned),"condition reentry avoids the previous chosen source");
            ExternalRuleService.setEnabled("external:"+rule,false);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"stopping the last display rule restores original appearance");
            ExternalRuleService.start(f.level.getServer(),f.isolated);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"disabled skin rule remains disabled after file reload");
            ExternalRuleService.setEnabled("external:"+rule,true);UUID resumed=skin(f.a,f.b);check(!resumed.equals(reentered),"last-source memory survives last-rule disable and reenable");
            ExternalRuleService.start(f.level.getServer(),f.isolated);check(skin(f.a,f.b).equals(resumed),"active reload with stable card identity is not another condition entry");
            var payload=new ClientboundPlayerViewPayload(f.level.dimension().location(),f.b.getUUID(),false,PlayerViewTracker.project(f.a,f.b));
            var bytes=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try{ClientboundPlayerViewPayload.STREAM_CODEC.encode(bytes,payload);check(ClientboundPlayerViewPayload.STREAM_CODEC.decode(bytes).equals(payload)&&bytes.readableBytes()==0,"skin source survives exact wire round-trip alongside value output");}finally{bytes.release();}
            check(f.mod.getHolderBridge().ofPlayer(f.a).getRaw(SAN).orElseThrow()==99&&f.mod.getHolderBridge().ofPlayer(f.b).getRaw(SAN).orElseThrow()==20,"random appearance never writes player values");
            RealityMod.LOGGER.info("EXTERNAL_PLAYER_SKIN_ENTRY_PASS live publish, identical-policy distinct cards, no idle reroll, condition/toggle avoidRepeat, reload and wire roundtrip");h.succeed();
        }
    }

    /** Test-only roster transition: preserve the actor and connection for deterministic cleanup. */
    @SuppressWarnings("unchecked")
    private static Runnable rosterOffline(net.minecraft.server.MinecraftServer server,ServerPlayer player)throws Exception{
        var listField=net.minecraft.server.players.PlayerList.class.getDeclaredField("players");listField.setAccessible(true);
        var mapField=net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");mapField.setAccessible(true);
        var players=(List<ServerPlayer>)listField.get(server.getPlayerList());var byId=(Map<UUID,ServerPlayer>)mapField.get(server.getPlayerList());int index=players.indexOf(player);
        check(index>=0&&byId.get(player.getUUID())==player,"selected source initially is a real online roster entry");
        players.remove(player);byId.remove(player.getUUID());PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
        return ()->{if(!players.contains(player))players.add(Math.min(index,players.size()),player);byId.put(player.getUUID(),player);};
    }

    @GameTest(template="empty",batch="external_player_skin_offline",timeoutTicks=40)
    public static void online_skin_retains_departed_source_without_borrowing_another_observers_state(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            f.publish(skinDocument());for(var player:List.of(f.a,f.b,f.c,f.unbound))f.values(player,1,20);
            // Self-view keeps the selected source distinct from observer A, so source logout
            // does not also destroy the observer whose stable projection is under examination.
            UUID chosen=skin(f.a,f.a);var candidates=List.of(f.b,f.c,f.unbound);
            var source=candidates.stream().filter(p->p.getUUID().equals(chosen)).findFirst().orElseThrow();
            var other=candidates.stream().filter(p->p!=source).findFirst().orElseThrow();UUID otherChoice=skin(other,f.a);
            var restore=rosterOffline(f.level.getServer(),source);
            try{
                check(f.level.getServer().getPlayerList().getPlayer(chosen)==null,"selected skin source really left the online roster");
                for(int i=0;i<1000;i++)check(skin(f.a,f.a).equals(chosen),"source logout does not retarget a still-active skin choice");
                check(skin(other,f.a).equals(otherChoice),"another observer keeps its own existing choice during source departure");
                f.mod.getHolderBridge().ofPlayer(f.a).set(SIGHT,0);check(PlayerViewTracker.project(f.a,f.a).isEmpty(),"A losing sight revokes only A's view");
                check(skin(other,f.a).equals(otherChoice),"A's eligibility loss cannot clear another observer's skin state");
                f.mod.getHolderBridge().ofPlayer(f.a).set(SIGHT,1);UUID reentered=skin(f.a,f.a);
                check(!reentered.equals(chosen)&&f.level.getServer().getPlayerList().getPlayer(reentered)!=null,"new condition entry draws only a currently online source");
                f.mod.getHolderBridge().ofPlayer(other).set(SIGHT,0);check(PlayerViewTracker.project(other,f.a).isEmpty(),"other observer revokes independently");
                check(skin(f.a,f.a).equals(reentered),"other observer's revocation does not change A's new choice");
                restore.run();restore=()->{};check(skin(f.a,f.a).equals(reentered),"source rejoining does not reroll an active projection");
                check(f.mod.getHolderBridge().ofPlayer(f.a).getRaw(SAN).orElseThrow()==20,"skin lifecycle never changes target values");
                RealityMod.LOGGER.info("EXTERNAL_PLAYER_SKIN_OFFLINE_PASS real roster logout, held source identity, observer isolation and online-only reentry; native skin texture visual tested separately");h.succeed();
            }finally{restore.run();}
        }
    }

    private ExternalPlayerViewGameTests(){}
}

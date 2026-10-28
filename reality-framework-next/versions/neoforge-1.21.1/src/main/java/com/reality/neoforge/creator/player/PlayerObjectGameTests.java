package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_player_objects_qa") @PrefixGameTestTemplate(false)
public final class PlayerObjectGameTests {
    private static void check(boolean value,String label){if(!value)throw new GameTestAssertException(label);}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"playerformqa:power","domain":"player","initial":0}],"canvas":{"boards":[{"id":"forms-game","name":"原生玩家形态","enabled":true,"nodes":[
        {"id":"a","type":"object","kind":"player","props":{}},
        {"id":"health","type":"function","ability":"health","parentId":"a","params":{"health":30}},
        {"id":"first","type":"trigger","event":"use_air"},
        {"id":"test","type":"check","mode":"all","priority":10,"conditions":[{"source":"target","ref":"playerformqa:power","op":">=","right":"number","value":2}]},
        {"id":"b","type":"object","kind":"player","props":{"skinSource":"fixed_player","skinPlayer":"Alex"}},
        {"id":"attrs","type":"function","ability":"player_attributes","parentId":"b","params":{"armor":8,"attackRange":6,"blockRange":9}},
        {"id":"next","type":"trigger","event":"use"},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"playerformqa:power","value":1}],
        "edges":[{"from":"a","to":"health","port":"next","mount":true},{"from":"a","to":"first","port":"next"},{"from":"first","to":"test","port":"next"},{"from":"test","to":"b","port":"yes"},{"from":"b","to":"attrs","port":"next","mount":true},{"from":"b","to":"next","port":"next"},{"from":"next","to":"out","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="player_objects",timeoutTicks=120)
    public static void attributes_switch_native_actions_isolation_and_cleanup(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("player-forms-qa-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(h.getLevel());var b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;var leave=ExternalEditorGameTests.onlineForTest(server,a,b);
        try{
            CreatorWorkbenchService.start(server,data);var doc=document();
            var expandedBoard=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            expandedBoard.getAsJsonArray("nodes").add(JsonParser.parseString("""
                {"id":"mobility","type":"function","ability":"player_mobility","parentId":"b","params":{"jumpStrength":0.8,"stepHeight":1.2,"gravity":0.04,"safeFallDistance":8,"fallDamageMultiplier":0.5,"sneakingSpeed":0.6}}
                """));
            expandedBoard.getAsJsonArray("nodes").add(JsonParser.parseString("""
                {"id":"environment","type":"function","ability":"player_survival","parentId":"b","params":{"oxygenBonus":4,"submergedMiningSpeed":1,"waterMovementEfficiency":0.8,"burningTime":0.5,"explosionKnockbackResistance":0.7}}
                """));
            for(String child:List.of("mobility","environment"))expandedBoard.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"b\",\"to\":\""+child+"\",\"port\":\"next\",\"mount\":true}"));
            var expanded=Map.ofEntries(Map.entry(Attributes.JUMP_STRENGTH,.8),Map.entry(Attributes.STEP_HEIGHT,1.2),Map.entry(Attributes.GRAVITY,.04),Map.entry(Attributes.SAFE_FALL_DISTANCE,8.0),Map.entry(Attributes.FALL_DAMAGE_MULTIPLIER,.5),Map.entry(Attributes.SNEAKING_SPEED,.6),Map.entry(Attributes.OXYGEN_BONUS,4.0),Map.entry(Attributes.SUBMERGED_MINING_SPEED,1.0),Map.entry(Attributes.WATER_MOVEMENT_EFFICIENCY,.8),Map.entry(Attributes.BURNING_TIME,.5),Map.entry(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE,.7));
            var baseline=new HashMap<net.minecraft.core.Holder<Attribute>,Double>();for(var key:expanded.keySet())baseline.put(key,a.getAttributeValue(key));
            String id=ExternalRuleService.publish(a,doc,"forms-game").get("id").getAsString();var power=VariableId.parse("playerformqa:power");
            for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());mod.getHolderBridge().ofPlayer(p).set(power,2);PlayerObjectRuntime.update(p);}
            check(a.getMaxHealth()==30&&b.getMaxHealth()==30,"player health subcard changes actual maximum");a.setHealth(7);PlayerObjectRuntime.update(a);check(a.getHealth()==7,"no repeated healing");
            var other=ResourceLocation.parse("othermod:armor");a.getAttribute(Attributes.ARMOR).addTransientModifier(new AttributeModifier(other,2,AttributeModifier.Operation.ADD_VALUE));
            ExternalRuleService.nativePlayerEvent(EventType.ON_USE_AIR,a,"one-click");ExternalRuleService.nativePlayerEvent(EventType.ON_USE_COMPLETE,a,"one-click");
            check(mod.getHolderBridge().ofPlayer(a).get(power)==2,"same native action does not fire destination");PlayerObjectRuntime.update(a);
            check(a.getAttributeValue(Attributes.ARMOR)==10&&a.entityInteractionRange()==6&&a.blockInteractionRange()==9,"native armor and ranges; foreign modifier retained");
            check(b.getAttributeValue(Attributes.ARMOR)==0&&b.getMaxHealth()==30,"other player stays in own form");
            for(var entry:expanded.entrySet()){
                check(Math.abs(a.getAttributeValue(entry.getKey())-entry.getValue())<1e-6,"expanded attribute applied: "+entry.getKey());
                check(Math.abs(b.getAttributeValue(entry.getKey())-baseline.get(entry.getKey()))<1e-6,"expanded attribute isolated: "+entry.getKey());
            }
            check(PlayerViewTracker.project(b,a).stream().anyMatch(v->v.kind().equals("skin")&&v.skinPlayer().equalsIgnoreCase("Alex")),"selected form skin projected");
            ExternalRuleService.nativePlayerEvent(EventType.ON_USE_COMPLETE,a,"next-click");check(mod.getHolderBridge().ofPlayer(a).get(power)==3,"B accepts next input");
            CreatorWorkbenchService.start(server,data);PlayerObjectRuntime.update(a);check(a.getAttributeValue(Attributes.ARMOR)==10,"stage survives service reload");
            ExternalRuleService.setEnabled("external:"+id,false);check(a.getAttributeValue(Attributes.ARMOR)==2&&a.entityInteractionRange()==3&&a.blockInteractionRange()==4.5,"disable clears only owned attributes");
            for(var entry:baseline.entrySet())check(Math.abs(a.getAttributeValue(entry.getKey())-entry.getValue())<1e-6,"disable restores expanded attribute: "+entry.getKey());
            ExternalRuleService.setEnabled("external:"+id,true);PlayerObjectRuntime.update(a);ExternalRuleService.withdraw(a,"forms-game");check(a.getAttributeValue(Attributes.ARMOR)==2,"withdraw removes attributes");
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id","pure-game");board.getAsJsonArray("nodes").asList().removeIf(n->n.getAsJsonObject().get("id").getAsString().equals("first"));board.getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("first"));for(var e:board.getAsJsonArray("edges"))if(e.getAsJsonObject().get("from").getAsString().equals("first"))e.getAsJsonObject().addProperty("from","a");
            ExternalRuleService.publish(a,doc,"pure-game");PlayerObjectRuntime.update(b);check(b.getAttributeValue(Attributes.ARMOR)==8,"pure check selects B");mod.getHolderBridge().ofPlayer(b).set(power,0);PlayerObjectRuntime.update(b);check(b.getMaxHealth()==30&&b.getAttributeValue(Attributes.ARMOR)==0,"false condition returns to A");
            RealityMod.LOGGER.info("PLAYER_OBJECT_NATIVE_PASS health armor reach, next input only, per-player stages, skin, reload, disable, withdraw, pure checks");h.succeed();
        }finally{leave.run();CreatorWorkbenchService.start(server,original);a.discard();b.discard();}
    }
}

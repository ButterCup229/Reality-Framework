package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Isolated server integration: real journals, clock dispatch, progress files and two players. */
@GameTestHolder("reality_trigger_conditions_qa") @PrefixGameTestTemplate(false)
public final class TriggerConditionGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static VariableId id(String key){return VariableId.parse("gateqa:"+key);}
    private static JsonObject document(){return JsonParser.parseString("""
      {
        "privateContent": {
          "studio": {
            "variables": [
              {
                "id": "gateqa:x",
                "domain": "player",
                "initial": 0
              },
              {
                "id": "gateqa:y",
                "domain": "player",
                "initial": 0
              },
              {
                "id": "gateqa:w",
                "domain": "world",
                "initial": 0
              },
              {
                "id": "gateqa:clock",
                "domain": "player",
                "initial": 0
              },
              {
                "id": "gateqa:delay",
                "domain": "player",
                "initial": 0
              },
              {
                "id": "gateqa:combo",
                "domain": "player",
                "initial": 0
              },
              {
                "id": "gateqa:seq",
                "domain": "player",
                "initial": 0
              }
            ],
            "canvas": {
              "boards": [
                {
                  "id": "gate-qa",
                  "name": "条件启停",
                  "scope": "event",
                  "enabled": false,
                  "nodes": [
                    {
                      "id": "root",
                      "type": "object",
                      "kind": "player",
                      "props": {}
                    },
                    {
                      "id": "world",
                      "type": "check",
                      "mode": "all",
                      "priority": 4,
                      "conditions": [
                        {
                          "source": "world",
                          "ref": "gateqa:w",
                          "op": "has",
                          "right": "number",
                          "value": 0
                        }
                      ]
                    },
                    {
                      "id": "clock-condition",
                      "type": "check",
                      "mode": "all",
                      "priority": 0,
                      "conditions": [
                        {
                          "source": "actor",
                          "ref": "gateqa:x",
                          "op": ">=",
                          "right": "number",
                          "value": 1
                        }
                      ]
                    },
                    {
                      "id": "clock",
                      "type": "trigger",
                      "event": "tick",
                      "ticks": 4
                    },
                    {
                      "id": "clock-out",
                      "type": "effect",
                      "effect": "add",
                      "target": "actor",
                      "ref": "gateqa:clock",
                      "value": 1
                    },
                    {
                      "id": "jump-condition",
                      "type": "check",
                      "mode": "all",
                      "priority": 0,
                      "conditions": [
                        {
                          "source": "actor",
                          "ref": "gateqa:x",
                          "op": "has",
                          "right": "number",
                          "value": 0
                        }
                      ]
                    },
                    {
                      "id": "jump",
                      "type": "trigger",
                      "event": "jump",
                      "mounts": {
                        "timer": {
                          "enabled": true,
                          "mode": "delay",
                          "unit": "tick",
                          "ticks": 10,
                          "exit": "continue"
                        }
                      }
                    },
                    {
                      "id": "post",
                      "type": "check",
                      "mode": "all",
                      "priority": 3,
                      "conditions": [
                        {
                          "source": "actor",
                          "ref": "gateqa:y",
                          "op": ">=",
                          "right": "number",
                          "value": 1
                        }
                      ]
                    },
                    {
                      "id": "delay-out",
                      "type": "effect",
                      "effect": "add",
                      "target": "actor",
                      "ref": "gateqa:delay",
                      "value": 1
                    },
                    {
                      "id": "combo-condition",
                      "type": "check",
                      "mode": "all",
                      "priority": 0,
                      "conditions": [
                        {
                          "source": "actor",
                          "ref": "gateqa:x",
                          "op": "has",
                          "right": "number",
                          "value": 0
                        }
                      ]
                    },
                    {
                      "id": "combo",
                      "type": "trigger",
                      "event": "use",
                      "events": [
                        "use",
                        "attack"
                      ],
                      "eventMode": "all",
                      "eventWindow": 0
                    },
                    {
                      "id": "combo-out",
                      "type": "effect",
                      "effect": "add",
                      "target": "actor",
                      "ref": "gateqa:combo",
                      "value": 1
                    },
                    {
                      "id": "eat",
                      "type": "trigger",
                      "event": "eat"
                    },
                    {
                      "id": "middle",
                      "type": "check",
                      "mode": "all",
                      "priority": 2,
                      "conditions": [
                        {
                          "source": "actor",
                          "ref": "gateqa:x",
                          "op": "has",
                          "right": "number",
                          "value": 0
                        }
                      ]
                    },
                    {
                      "id": "hurt",
                      "type": "trigger",
                      "event": "hurt"
                    },
                    {
                      "id": "seq-out",
                      "type": "effect",
                      "effect": "add",
                      "target": "actor",
                      "ref": "gateqa:seq",
                      "value": 1
                    }
                  ],
                  "edges": [
                    {
                      "from": "root",
                      "to": "world",
                      "port": "next"
                    },
                    {
                      "from": "world",
                      "to": "clock-condition",
                      "port": "yes"
                    },
                    {
                      "from": "clock",
                      "to": "clock-out",
                      "port": "next"
                    },
                    {
                      "from": "root",
                      "to": "jump-condition",
                      "port": "next"
                    },
                    {
                      "from": "jump",
                      "to": "post",
                      "port": "next"
                    },
                    {
                      "from": "post",
                      "to": "delay-out",
                      "port": "yes"
                    },
                    {
                      "from": "root",
                      "to": "combo-condition",
                      "port": "next"
                    },
                    {
                      "from": "combo",
                      "to": "combo-out",
                      "port": "next"
                    },
                    {
                      "from": "root",
                      "to": "eat",
                      "port": "next"
                    },
                    {
                      "from": "eat",
                      "to": "middle",
                      "port": "next"
                    },
                    {
                      "from": "middle",
                      "to": "hurt",
                      "port": "yes"
                    },
                    {
                      "from": "hurt",
                      "to": "seq-out",
                      "port": "next"
                    },
                    {
                      "from": "clock-condition",
                      "to": "clock",
                      "port": "yes"
                    },
                    {
                      "from": "jump-condition",
                      "to": "jump",
                      "port": "yes"
                    },
                    {
                      "from": "combo-condition",
                      "to": "combo",
                      "port": "yes"
                    }
                  ]
                }
              ]
            }
          }
        }
      }
      """).getAsJsonObject();}
    @GameTest(template="empty",batch="trigger_conditions",timeoutTicks=90)
    public static void reactive_gates_isolate_players_cancel_stale_work_and_keep_postconditions_live(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("condition-gates-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,isolated);for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            String rule=ExternalRuleService.publish(a,document(),"gate-qa").get("id").getAsString();var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var wh=mod.getHolderBridge().ofLevel(level);
            for(var holder:List.of(ah,bh))for(String key:List.of("clock","delay","combo","seq"))holder.set(id(key),0);
            ah.set(id("x"),1);ah.set(id("y"),1);wh.set(id("w"),0);ExternalRuleService.setEnabled("external:"+rule,true);
            java.util.function.BiConsumer<EventType,String> event=(type,token)->ExternalRuleService.nativePlayerEvent(type,a,token);
            event.accept(EventType.ON_USE_COMPLETE,"old-use");event.accept(EventType.ON_JUMP,"old-jump");event.accept(EventType.ON_EAT_COMPLETE,"old-eat");
            ah.removeExplicit(id("x"));ah.set(id("x"),1); // close and reopen before the next tick must still cancel old work
            event.accept(EventType.ON_DAMAGE,"old-attack");event.accept(EventType.ON_DAMAGED,"old-hurt");
            check(ah.get(id("combo"))==0&&ah.get(id("seq"))==0,"closed/reopened gates cannot revive partial event history");
            event.accept(EventType.ON_USE_COMPLETE,"new-use");check(ah.get(id("combo"))==1,"new ALL round accepts both new inputs");
            event.accept(EventType.ON_EAT_COMPLETE,"new-eat");event.accept(EventType.ON_DAMAGED,"new-hurt");check(ah.get(id("seq"))==1,"new sequential round works");
            var frozen=new double[2];
            h.runAfterDelay(9,()->{try{check(ah.get(id("clock"))>0&&bh.get(id("clock"))==0,"initial state subscribes A and not B without a change trigger");frozen[0]=ah.get(id("clock"));ah.removeExplicit(id("x"));bh.set(id("x"),1);}catch(Throwable e){cleanup.run();throw e;}});
            h.runAfterDelay(18,()->{try{check(ah.get(id("delay"))==0,"old delay must stay cancelled");check(ah.get(id("clock"))==frozen[0]&&bh.get(id("clock"))>0,"personal updates cannot change other player's gate");frozen[1]=bh.get(id("clock"));wh.removeExplicit(id("w"));ah.set(id("x"),1);ah.removeExplicit(id("y"));event.accept(EventType.ON_JUMP,"post-live");}catch(Throwable e){cleanup.run();throw e;}});
            h.runAfterDelay(23,()->{try{check(ah.get(id("clock"))==frozen[0]&&bh.get(id("clock"))==frozen[1],"world prerequisite stops both periodic paths");ah.set(id("y"),1);}catch(Throwable e){cleanup.run();throw e;}});
            h.runAfterDelay(32,()->{try{check(ah.get(id("delay"))==1,"downstream condition uses its value at output time");wh.set(id("w"),0);event.accept(EventType.ON_JUMP,"cancel-before-restart");ah.removeExplicit(id("x"));ah.set(id("x"),1);CreatorWorkbenchService.start(server,isolated);}catch(Throwable e){cleanup.run();throw e;}});
            h.runAfterDelay(44,()->{try{check(ah.get(id("clock"))>frozen[0]&&bh.get(id("clock"))>frozen[1],"reload rebuilds subscriptions from current values");check(ah.get(id("delay"))==1,"restart cannot replay cancelled/completed waits");RealityMod.LOGGER.info("TRIGGER_CONDITION_NATIVE_PASS initial values, same-tick close/reopen, personal/world isolation, ALL and sequence reset, cancelled delay, live postcondition, reload");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

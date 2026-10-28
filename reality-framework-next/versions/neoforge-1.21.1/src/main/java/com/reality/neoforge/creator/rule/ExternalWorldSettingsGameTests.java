package com.reality.neoforge.creator.rule;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_world_settings_qa") @PrefixGameTestTemplate(false)
public final class ExternalWorldSettingsGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject document(String id,String event,boolean delay){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"worldqa:gate","domain":"world","initial":10}],"canvas":{"boards":[{"id":"%s","name":"%s","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"event","type":"trigger","event":"%s"%s},
        {"id":"guard","type":"check","mode":"all","priority":5,"conditions":[{"source":"world","ref":"worldqa:gate","op":"<=","right":"number","value":20}]},
        {"id":"time","type":"function","ability":"world_time","parentId":"root","enabled":true,"params":{"timeAction":"%s","timeValue":%d,"cycle":false}},
        {"id":"weather","type":"function","ability":"world_weather","parentId":"root","enabled":true,"params":{"weather":"%s","weatherDuration":200}},
        {"id":"rule","type":"function","ability":"world_rules","parentId":"root","enabled":true,"params":{"ruleName":"mobGriefing","ruleEnabled":false}}],
        "edges":[{"from":"root","to":"event","port":"next"},{"from":"event","to":"guard","port":"next"},
        {"from":"root","to":"time","port":"next","mount":true},{"from":"root","to":"weather","port":"next","mount":true},{"from":"root","to":"rule","port":"next","mount":true},
        {"from":"guard","to":"time","port":"yes"},{"from":"guard","to":"weather","port":"yes"},{"from":"guard","to":"rule","port":"yes"}]}]}}}}
        """.formatted(id,id,event,delay?",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":4,\"unit\":\"tick\",\"exit\":\"continue\"}}":"",delay?"add":"set",delay?1200:6000,delay?"rain":"thunder")).getAsJsonObject();}
    private static JsonObject watcher(String id,String event){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"worldqa:%s","domain":"world","initial":0}],"canvas":{"boards":[{"id":"%s","name":"%s","scope":"all","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"event","type":"function","ability":"world_event","parentId":"root","enabled":true,"params":{"worldEvent":"%s","dimension":"minecraft:overworld"}},
        {"id":"out","type":"effect","effect":"add","target":"world","ref":"worldqa:%s","value":1}],
        "edges":[{"from":"root","to":"event","port":"next","mount":true},{"from":"event","to":"out","port":"next"}]}]}}}}
        """.formatted(id,id,id,event,id)).getAsJsonObject();}
    @GameTest(template="empty",batch="world_settings",timeoutTicks=35)
    public static void trigger_only_native_settings_weather_event_and_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("world-settings-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var closed=new boolean[1];
        var originalTime=new HashMap<net.minecraft.server.level.ServerLevel,Long>();for(var l:server.getAllLevels())originalTime.put(l,l.getDayTime());
        var rules=server.getGameRules();boolean oldCycle=rules.getBoolean(GameRules.RULE_DAYLIGHT),oldGrief=rules.getBoolean(GameRules.RULE_MOBGRIEFING);var weather=server.getWorldData().overworldData();int clear=weather.getClearWeatherTime(),rain=weather.getRainTime(),thunder=weather.getThunderTime();boolean raining=weather.isRaining(),thundering=weather.isThundering();
        Runnable cleanup=()->{if(closed[0])return;closed[0]=true;leave.run();a.discard();b.discard();ExternalRuleService.start(server,data);originalTime.forEach(net.minecraft.server.level.ServerLevel::setDayTime);rules.getRule(GameRules.RULE_DAYLIGHT).set(oldCycle,server);rules.getRule(GameRules.RULE_MOBGRIEFING).set(oldGrief,server);weather.setClearWeatherTime(clear);weather.setRainTime(rain);weather.setThunderTime(thunder);weather.setRaining(raining);weather.setThundering(thundering);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalRuleService.start(server,workspace);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false,server);rules.getRule(GameRules.RULE_MOBGRIEFING).set(true,server);for(var l:server.getAllLevels())l.setDayTime(1000);level.setWeatherParameters(200,200,false,false);
            ExternalWorldEvents.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            ExternalRuleService.publish(a,document("world-now","interact",false),"world-now");ExternalRuleService.publish(a,document("world-wait","attack",true),"world-wait");
            ExternalRuleService.publish(a,watcher("weather_count","weather_change"),"weather_count");ExternalRuleService.publish(a,watcher("load_count","world_load"),"load_count");
            var world=mod.getHolderBridge().ofLevel(level);var gate=VariableId.parse("worldqa:gate");var weatherCount=VariableId.parse("worldqa:weather_count");var loadCount=VariableId.parse("worldqa:load_count");world.set(weatherCount,0);world.set(loadCount,0);
            ExternalRuleService.setEnabled("world-now",false);ExternalRuleService.setEnabled("world-now",true);
            check(level.getDayTime()==1000&&!weather.isRaining()&&rules.getBoolean(GameRules.RULE_MOBGRIEFING),"publication and enable never apply settings");
            world.set(gate,50);ExternalRuleService.dispatch("interact",a,"minecraft:overworld");check(level.getDayTime()==1000,"failed live guard does not change native time");
            world.set(gate,10);ExternalRuleService.dispatch("interact",a,"minecraft:overworld");for(var l:server.getAllLevels())check(l.getDayTime()==6000,"native time applies across loaded dimensions");
            check(weather.isRaining()&&weather.isThundering()&&!rules.getBoolean(GameRules.RULE_MOBGRIEFING),"trigger writes native weather and game rule");
            ExternalWorldEvents.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));ExternalWorldEvents.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server));
            check(world.get(weatherCount)==1,"weather transition occurs once; same world output is merged across A/B");
            ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(level.getDayTime()==6000,"accepted wait does not fire early");
            h.runAfterDelay(1,()->guarded.accept(()->ExternalRuleService.start(server,workspace)));
            h.runAfterDelay(9,()->guarded.accept(()->{try{
                check(level.getDayTime()==7200,"accepted native world wait survives service reload exactly once");check(weather.isRaining()&&!weather.isThundering(),"delayed weather output uses native state");
                check(world.get(weatherCount)==2,"second native weather transition remains observable after reload");check(world.get(loadCount)==0,"editor publication and service reload do not manufacture a dimension load");
                RealityMod.LOGGER.info("WORLD_SETTINGS_NATIVE_PASS trigger-only publication/enable, live guard, native time/weather/gamerule, simultaneous player merge, delayed reload and no fabricated world load");h.succeed();
            }finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    private ExternalWorldSettingsGameTests(){}
}

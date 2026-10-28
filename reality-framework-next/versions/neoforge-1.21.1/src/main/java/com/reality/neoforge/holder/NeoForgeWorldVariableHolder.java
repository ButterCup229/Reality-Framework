package com.reality.neoforge.holder;

import com.reality.common.creator.effect.WorldActionTarget;
import com.reality.common.creator.player.PlayerRecipientSource;
import com.reality.common.creator.trigger.TriggerQuotaTarget;

import com.reality.core.creator.rule.CanvasWorldAction;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import java.util.*;

/** Shared world variables remain in the original store. Native settings use
 * Minecraft's time/weather/rule APIs, never commands or a second variable map. */
final class NeoForgeWorldVariableHolder implements VariableHolder,WorldActionTarget,TriggerQuotaTarget,PlayerRecipientSource {
    @Override public List<VariableHolder> onlineEffectPlayers(){
        if(!server.isSameThread())throw new IllegalStateException("效果玩家选择只能在服务端主线程执行");
        var bridge=com.reality.neoforge.RealityMod.getInstance().getHolderBridge();
        return server.getPlayerList().getPlayers().stream().filter(p->!p.isRemoved()).map(bridge::ofPlayer).toList();
    }
    public TriggerQuotaTarget.Account triggerQuota(com.reality.core.creator.trigger.CanvasTriggerQuota q){return com.reality.neoforge.creator.trigger.TriggerQuotaService.account(server,q,null);}
    private final MinecraftServer server;private final VariableHolder values;
    NeoForgeWorldVariableHolder(MinecraftServer server,VariableHolder values){this.server=server;this.values=values;}
    public HolderType type(){return values.type();}public String holderId(){return values.holderId();}
    public double get(VariableId id){return values.get(id);}public OptionalDouble getRaw(VariableId id){return values.getRaw(id);}
    public double set(VariableId id,double value){return values.set(id,value);}public double add(VariableId id,double value){return values.add(id,value);}
    public boolean has(VariableId id){return values.has(id);}public void reset(VariableId id){values.reset(id);}public void removeExplicit(VariableId id){values.removeExplicit(id);}
    public Map<VariableId,Double> snapshot(){return values.snapshot();}public List<TemporaryModifier> modifiers(){return values.modifiers();}
    public void modifiers(List<TemporaryModifier> entries){values.modifiers(entries);}public long gameTime(){return values.gameTime();}
    public Map<VariableId,String> grantSources(){return values.grantSources();}public String grantSource(VariableId id){return values.grantSource(id);}
    public void grantSource(VariableId id,String source){values.grantSource(id,source);}
    private record Weather(int clear,int rain,int thunder,boolean raining,boolean thundering){}
    @Override public List<WorldActionTarget.Change> planWorldActions(Map<String,CanvasWorldAction.Value> operations){
        if(!server.isSameThread()||server.overworld()==null)throw new IllegalStateException("世界设置只能在服务端主线程执行");
        var keys=new HashMap<String,GameRules.Key<GameRules.BooleanValue>>();
        GameRules.visitGameRuleTypes(new GameRules.GameRuleTypeVisitor(){@Override public void visitBoolean(GameRules.Key<GameRules.BooleanValue> key,GameRules.Type<GameRules.BooleanValue> type){keys.put(key.getId(),key);}});
        var changes=new ArrayList<WorldActionTarget.Change>();var data=server.getWorldData().overworldData();
        for(var entry:operations.entrySet()){
            String key=entry.getKey();var v=entry.getValue();
            if(key.equals("time")){
                var before=times();var after=new LinkedHashMap<ServerLevel,Long>();before.forEach((level,value)->after.put(level,v.operation().equals("add")?Math.addExact(value,v.number()):v.number()));
                changes.add(change(key,before,Map.copyOf(after),this::times,values->values.forEach(ServerLevel::setDayTime)));
            }else if(key.startsWith("rule:")){
                var id=keys.get(key.substring(5));if(id==null)throw new IllegalArgumentException("不存在此布尔游戏规则："+key.substring(5));var rule=server.getGameRules().getRule(id);
                changes.add(change(key,rule.get(),v.flag(),rule::get,value->rule.set(value,server)));
            }else if(key.equals("weather")){
                java.util.function.Supplier<Weather> current=()->new Weather(data.getClearWeatherTime(),data.getRainTime(),data.getThunderTime(),data.isRaining(),data.isThundering());int ticks=Math.toIntExact(v.number());
                var after=new Weather(v.text().equals("clear")?ticks:0,ticks,ticks,!v.text().equals("clear"),v.text().equals("thunder"));
                changes.add(change(key,current.get(),after,current,value->{data.setClearWeatherTime(value.clear());data.setRainTime(value.rain());data.setThunderTime(value.thunder());data.setRaining(value.raining());data.setThundering(value.thundering());}));
            }else throw new IllegalArgumentException("未知世界设置："+key);
        }
        return List.copyOf(changes);
    }
    private Map<ServerLevel,Long> times(){var values=new LinkedHashMap<ServerLevel,Long>();for(var level:server.getAllLevels())values.put(level,level.getDayTime());return Map.copyOf(values);}
    private <T> WorldActionTarget.Change change(String channel,T before,T after,java.util.function.Supplier<T> current,java.util.function.Consumer<T> write){
        return new WorldActionTarget.Change(){
            private boolean applied;
            public String channel(){return channel;}public Object before(){return before;}public Object after(){return after;}
            public void apply(){
                if(!server.isSameThread())throw new IllegalStateException("世界设置线程发生变化");
                if(!Objects.equals(before,current.get()))throw new IllegalStateException("提交前世界设置发生变化："+channel);
                applied=true;write.accept(after);
            }
            public void restore(){
                if(!applied)return;
                // Only this failed commit is reversed; later cancellation never calls here.
                write.accept(before);applied=false;
            }
        };
    }
}

package com.reality.neoforge.holder;

import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.holder.RuleEffectSource;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import java.util.*;

/** Per-source contributions supplement vanilla's lossy same-type merge. Vanilla still
 * ticks, renders and applies effects. Only an invalidated rule causes reconstruction.
 * The ledger lives in entity NBT, and its clock advances with native effect ticks (not
 * wall time or offline time). Milk/explicit clear removes every contribution of a type. */
@EventBusSubscriber(modid="reality")
public final class NativeRuleStatuses {
    private static final String KEY="reality:rule_statuses";
    private record Addition(MobEffectInstance effect,RuleEffectSource source,com.reality.core.creator.effect.CanvasStatusPresentation presentation){}
    private static final ThreadLocal<Addition> ADDING=new ThreadLocal<>();
    private static final Set<LivingEntity> REBUILDING=Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<LivingEntity,Map<UUID,ExternalRule>> CHECKED=new WeakHashMap<>();
    private static MinecraftServer server;
    private static long nextWarning;
    private static Map<UUID,ExternalRule> rules=Map.of();

    public static void refresh(MinecraftServer current,Map<UUID,ExternalRule> catalog){
        server=current;rules=catalog;CHECKED.clear();
        var seen=Collections.newSetFromMap(new IdentityHashMap<LivingEntity,Boolean>());
        for(var level:server.getAllLevels())for(var e:level.getAllEntities())if(e instanceof LivingEntity living&&seen.add(living))retain(living);
        for(var player:server.getPlayerList().getPlayers())if(seen.add(player))retain(player);
    }
    public static void stop(){server=null;rules=Map.of();CHECKED.clear();REBUILDING.clear();nextWarning=0;}
    public static CompoundTag snapshot(LivingEntity entity){return entity.getPersistentData().contains(KEY)?entity.getPersistentData().getCompound(KEY).copy():null;}
    public static void restore(LivingEntity entity,CompoundTag snapshot,Runnable nativeRestore){
        boolean entered=REBUILDING.add(entity);
        try{nativeRestore.run();if(snapshot==null)entity.getPersistentData().remove(KEY);else entity.getPersistentData().put(KEY,snapshot.copy());CHECKED.remove(entity);}
        finally{if(entered)REBUILDING.remove(entity);}
    }
    public static void add(LivingEntity target,MobEffectInstance effect,Entity actor,RuleEffectSource source){
        add(target,effect,actor,source,null);
    }
    public static void add(LivingEntity target,MobEffectInstance effect,Entity actor,RuleEffectSource source,com.reality.core.creator.effect.CanvasStatusPresentation presentation){
        var before=ADDING.get();ADDING.set(new Addition(effect,source,presentation));
        try{target.addEffect(effect,actor);}finally{if(before==null)ADDING.remove();else ADDING.set(before);}
    }
    @SubscribeEvent public static void added(MobEffectEvent.Added event){
        var entity=event.getEntity();var effect=event.getEffectInstance();
        if(entity.level().isClientSide||REBUILDING.contains(entity)||effect.getEffect().value().isInstantenous())return;
        var addition=ADDING.get();var source=addition!=null&&addition.effect()==effect?addition.source():null;
        var presentation=addition!=null&&addition.effect()==effect?addition.presentation():null;
        String id=effect.getEffect().getRegisteredName();var root=entity.getPersistentData().getCompound(KEY);
        var types=root.getCompound("types");
        if(source==null&&presentation==null&&!types.contains(id))return;
        long now=root.getLong("clock");var entries=new ListTag();
        if(!types.contains(id)&&event.getOldEffectInstance()!=null)entries.add(entry(null,now,(CompoundTag)event.getOldEffectInstance().save()));
        else for(var tag:types.getList(id,Tag.TAG_COMPOUND)){
            var old=(CompoundTag)tag;var aged=aged(old.getCompound("effect"),now-old.getLong("at"));
            if(aged!=null)entries.add(copyPresentation(old,entry(source(old),now,aged)));
        }
        CompoundTag incoming=(CompoundTag)effect.save();boolean found=false;
        for(int i=0;i<entries.size();i++){var old=entries.getCompound(i);if(Objects.equals(source(old),source)){
            var merged=merge(null,old.getCompound("effect"));merged=merge(merged,incoming);
            entries.set(i,withPresentation(old,entry(source,now,(CompoundTag)merged.save(),presentation),now,incoming,presentation));found=true;break;
        }}
        if(!found)entries.add(withPresentation(null,entry(source,now,incoming,presentation),now,incoming,presentation));
        if(entries.size()>256||!types.contains(id)&&types.size()>=256)throw new IllegalStateException("药水来源数量超限；本次未添加");
        types.put(id,entries);root.put("types",types);entity.getPersistentData().put(KEY,root);
    }
    private static RuleEffectSource source(CompoundTag entry){
        if(!entry.contains("rule"))return null;
        if(!entry.hasUUID("rule")||!entry.contains("generation",Tag.TAG_LONG))throw new IllegalStateException("药水来源记录损坏，未猜测清理");
        return new RuleEffectSource(entry.getUUID("rule"),entry.getLong("generation"));
    }
    private static CompoundTag entry(RuleEffectSource source,long now,CompoundTag effect){
        return entry(source,now,effect,null);
    }
    private static CompoundTag entry(RuleEffectSource source,long now,CompoundTag effect,com.reality.core.creator.effect.CanvasStatusPresentation presentation){
        var entry=new CompoundTag();if(source!=null){entry.putUUID("rule",source.rule());entry.putLong("generation",source.generation());}
        entry.putLong("at",now);entry.put("effect",effect);StatusPresentationData.write(entry,presentation);return entry;
    }
    /** Keep display history separately from vanilla's effect merge. One slot per native
     * amplifier (0..255), so a short strong effect can reveal the longer weak label again. */
    private static CompoundTag withPresentation(CompoundTag previous,CompoundTag result,long now,CompoundTag incoming,com.reality.core.creator.effect.CanvasStatusPresentation presentation){
        var history=previous==null?new CompoundTag():previous.getCompound("presentations").copy();
        if(previous!=null&&!previous.contains("presentations")&&previous.contains("presentation")){
            var old=previous.getCompound("effect");int duration=old.getInt("duration");var slot=new CompoundTag();
            slot.putLong("until",duration<0?-1:previous.getLong("at")+duration);slot.put("presentation",previous.get("presentation").copy());history.put(Integer.toString(old.getInt("amplifier")),slot);
        }
        // Invalid cosmetic records cannot abort an otherwise valid native effect grant.
        for(String key:List.copyOf(history.getAllKeys())){
            int level;try{level=Integer.parseInt(key);}catch(NumberFormatException error){history.remove(key);continue;}
            var slot=history.getCompound(key);if(level<0||level>255||!slot.contains("until",Tag.TAG_LONG)||slot.getLong("until")>=0&&slot.getLong("until")<=now)history.remove(key);
        }
        int level=incoming.getInt("amplifier"),duration=incoming.getInt("duration");long until=duration<0?-1:now+duration;
        String key=Integer.toString(level);var old=history.getCompound(key);long oldUntil=old.getLong("until");
        if(level>=0&&level<=255&&(!history.contains(key)||until<0||oldUntil>=0&&until>oldUntil)){
            var slot=new CompoundTag();slot.putLong("until",until);StatusPresentationData.write(slot,presentation);history.put(key,slot);
        }
        result.put("presentations",history);return result;
    }
    private static CompoundTag copyPresentation(CompoundTag previous,CompoundTag next){
        for(String field:List.of("presentation","presentations"))if(previous.contains(field))next.put(field,previous.get(field).copy());return next;
    }
    private static com.reality.core.creator.effect.CanvasStatusPresentation presentation(CompoundTag entry,int amplifier,long now){
        if(!entry.contains("presentations"))return StatusPresentationData.read(entry);
        var slot=entry.getCompound("presentations").getCompound(Integer.toString(amplifier));
        return !slot.contains("until",Tag.TAG_LONG)||slot.getLong("until")>=0&&slot.getLong("until")<=now?null:StatusPresentationData.read(slot);
    }
    /** Keep the complete native hidden chain and private JavaScript causality metadata. */
    private static CompoundTag aged(CompoundTag effect,long elapsed){
        if(elapsed<0)throw new IllegalStateException("药水来源时钟倒退");
        var hidden=effect.contains("hidden_effect",Tag.TAG_COMPOUND)?aged(effect.getCompound("hidden_effect"),elapsed):null;
        int duration=effect.getInt("duration");if(duration!=-1&&duration<=elapsed){
            // In 1.21.1 hidden_effect stores Details, not a full instance: it omits id.
            // Only when promoting it to this root must it inherit the parent's type.
            if(hidden!=null&&effect.contains("id"))hidden.put("id",effect.get("id").copy());
            return hidden;
        }
        var result=effect.copy();if(duration!=-1)result.putInt("duration",(int)(duration-elapsed));
        if(hidden==null)result.remove("hidden_effect");else result.put("hidden_effect",hidden);return result;
    }
    private static MobEffectInstance merge(MobEffectInstance result,CompoundTag saved){
        return merge(result,saved,saved.get("id"));
    }
    private static MobEffectInstance merge(MobEffectInstance result,CompoundTag saved,Tag type){
        if(type==null)throw new IllegalStateException("药水来源缺少类型，未猜测恢复");
        if(saved.contains("hidden_effect",Tag.TAG_COMPOUND))result=merge(result,saved.getCompound("hidden_effect"),type);
        var top=saved.copy();top.remove("hidden_effect");top.put("id",type.copy());var next=MobEffectInstance.load(top);
        if(next==null)throw new IllegalStateException("无法恢复药水来源");
        if(result==null)return next;result.update(next);return result;
    }
    public static void retain(LivingEntity entity){
        if(entity.level().isClientSide||server==null||entity.getServer()!=server||REBUILDING.contains(entity)||!entity.getPersistentData().contains(KEY)||CHECKED.get(entity)==rules)return;
        var root=entity.getPersistentData().getCompound(KEY);var types=root.getCompound("types");long now=root.getLong("clock");
        for(String id:List.copyOf(types.getAllKeys())){
            var entries=types.getList(id,Tag.TAG_COMPOUND);boolean invalid=false;var kept=new ListTag();MobEffectInstance result=null;
            for(var tag:entries){var entry=(CompoundTag)tag;var source=source(entry);
                if(!com.reality.neoforge.creator.rule.ExternalRuleService.statusSourceActive(source)){invalid=true;continue;}
                var aged=aged(entry.getCompound("effect"),now-entry.getLong("at"));if(aged!=null){kept.add(copyPresentation(entry,entry(source,now,aged)));result=merge(result,aged);}
            }
            if(!invalid)continue;
            var holder=net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getHolder(net.minecraft.resources.ResourceLocation.parse(id)).orElseThrow();
            // A successful native cure/removal must never be resurrected from a ledger.
            if(entity.getEffect(holder)!=null){
                REBUILDING.add(entity);
                try{
                    if(result==null){if(!entity.removeEffect(holder)&&entity.hasEffect(holder))throw new IllegalStateException("其他模组阻止清除规则药水："+id);}
                    else{entity.forceAddEffect(result,null);if(entity.getEffect(holder)!=result)throw new IllegalStateException("其他模组阻止恢复剩余药水："+id);}
                }finally{REBUILDING.remove(entity);}
            }
            if(kept.stream().noneMatch(t->{var e=(CompoundTag)t;var history=e.getCompound("presentations");return e.contains("rule")||e.contains("presentation")||history.getAllKeys().stream().anyMatch(k->history.getCompound(k).contains("presentation"));})||entity.getEffect(holder)==null)types.remove(id);else types.put(id,kept);
        }
        if(types.isEmpty())entity.getPersistentData().remove(KEY);
        CHECKED.put(entity,rules);
    }
    public static void tickBegin(LivingEntity entity){
        try{retain(entity);}catch(RuntimeException error){long now=entity.level().getGameTime();if(now>=nextWarning){nextWarning=now+200;com.reality.neoforge.RealityMod.LOGGER.warn("规则药水清理被阻止；保留来源，稍后重试",error);}}
    }
    public static void tickEnd(LivingEntity entity){
        if(!entity.level().isClientSide&&entity.getPersistentData().contains(KEY)){
            var root=entity.getPersistentData().getCompound(KEY);root.putLong("clock",Math.addExact(root.getLong("clock"),1));
        }
    }
    /** Called only after a real removal. Cancelled NeoForge removals keep the ledger. */
    public static void removed(LivingEntity entity,MobEffectInstance effect){
        if(entity.level().isClientSide||REBUILDING.contains(entity)||!entity.getPersistentData().contains(KEY))return;
        var root=entity.getPersistentData().getCompound(KEY);var types=root.getCompound("types");types.remove(effect.getEffect().getRegisteredName());
        if(types.isEmpty())entity.getPersistentData().remove(KEY);
    }
    /** Force replacement by an unrelated mod replaces, rather than inherits, our ownership. */
    public static void forced(LivingEntity entity,MobEffectInstance effect){if(entity.getEffect(effect.getEffect())==effect)removed(entity,effect);}
    public record Display(String key,String fallback,com.reality.core.creator.effect.CanvasStatusPresentation presentation,long remaining,int level){}
    /** Read the current actor only; native cures and invalid rule generations suppress rows. */
    public static List<Display> displays(LivingEntity entity){
        var root=entity.getPersistentData().getCompound(KEY);var types=root.getCompound("types");long now=root.getLong("clock");var result=new ArrayList<Display>();
        for(String id:types.getAllKeys()){
            var holder=net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getHolder(net.minecraft.resources.ResourceLocation.parse(id)).orElse(null);
            if(holder==null||!entity.hasEffect(holder))continue;
            int i=0;for(var tag:types.getList(id,Tag.TAG_COMPOUND)){
                var entry=(CompoundTag)tag;var source=source(entry);int index=i++;
                if(!com.reality.neoforge.creator.rule.ExternalRuleService.statusSourceActive(source))continue;
                var current=aged(entry.getCompound("effect"),now-entry.getLong("at"));if(current==null)continue;
                var saved=MobEffectInstance.load(current);if(saved==null)continue;
                var presentation=presentation(entry,saved.getAmplifier(),now);if(!com.reality.core.creator.effect.CanvasStatusPresentation.shown(presentation))continue;
                result.add(new Display("native:"+id+":"+index,holder.value().getDisplayName().getString(),presentation,saved.getDuration(),saved.getAmplifier()+1));
            }
        }
        return List.copyOf(result);
    }
    private NativeRuleStatuses(){}
}

package com.reality.neoforge.creator.player;

import com.reality.core.creator.player.CanvasPlayerObjects;
import com.reality.core.creator.rule.ExternalRule;

import com.reality.neoforge.holder.ObjectStageData;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.util.*;

/** Server authoritative form attributes. Own transient modifiers never replace another mod's data. */
@EventBusSubscriber(modid="reality")
public final class PlayerObjectRuntime {
    private static final Map<String,Holder<Attribute>> ATTRIBUTES=Map.ofEntries(
        Map.entry("max_health",Attributes.MAX_HEALTH),Map.entry("attack_damage",Attributes.ATTACK_DAMAGE),Map.entry("attack_speed",Attributes.ATTACK_SPEED),
        Map.entry("armor",Attributes.ARMOR),Map.entry("armor_toughness",Attributes.ARMOR_TOUGHNESS),Map.entry("knockback_resistance",Attributes.KNOCKBACK_RESISTANCE),
        Map.entry("entity_interaction_range",Attributes.ENTITY_INTERACTION_RANGE),Map.entry("block_interaction_range",Attributes.BLOCK_INTERACTION_RANGE),
        Map.entry("movement_speed",Attributes.MOVEMENT_SPEED),Map.entry("block_break_speed",Attributes.BLOCK_BREAK_SPEED),
        Map.entry("jump_strength",Attributes.JUMP_STRENGTH),Map.entry("step_height",Attributes.STEP_HEIGHT),Map.entry("gravity",Attributes.GRAVITY),
        Map.entry("safe_fall_distance",Attributes.SAFE_FALL_DISTANCE),Map.entry("fall_damage_multiplier",Attributes.FALL_DAMAGE_MULTIPLIER),
        Map.entry("sneaking_speed",Attributes.SNEAKING_SPEED),Map.entry("oxygen_bonus",Attributes.OXYGEN_BONUS),
        Map.entry("submerged_mining_speed",Attributes.SUBMERGED_MINING_SPEED),Map.entry("water_movement_efficiency",Attributes.WATER_MOVEMENT_EFFICIENCY),
        Map.entry("burning_time",Attributes.BURNING_TIME),Map.entry("explosion_knockback_resistance",Attributes.EXPLOSION_KNOCKBACK_RESISTANCE));
    private static Map<UUID,ExternalRule> rules=Map.of();
    private record Capture(long tick,String key,Map<UUID,UUID> selected){}
    private record Input(ServerPlayer player,Map<UUID,UUID> selected){}
    private static final Map<ServerPlayer,Capture> captures=new WeakHashMap<>();
    private static final ThreadLocal<Input> current=new ThreadLocal<>();
    public interface Scope extends AutoCloseable {void close();}
    public static Scope event(ServerPlayer player,String key){
        var previous=current.get();if(rules.isEmpty())return ()->{};
        var saved=captures.get(player);long tick=player.level().getGameTime();
        if(key==null||saved==null||saved.tick()!=tick||!Objects.equals(saved.key(),key)){
            var selected=new HashMap<UUID,UUID>();for(var r:rules.values())selected.put(r.playerObjects().flow(),select(player,r).node());saved=new Capture(tick,key,selected);captures.put(player,saved);
        }
        current.set(new Input(player,saved.selected()));return ()->{if(previous==null)current.remove();else current.set(previous);};
    }
    private static final Set<ServerPlayer> touched=Collections.newSetFromMap(new WeakHashMap<>());
    static void refresh(List<ExternalRule> catalog){var next=new LinkedHashMap<UUID,ExternalRule>();for(var rule:catalog)if(rule.enabled()&&rule.playerObjects()!=null)next.put(rule.playerObjects().flow(),rule);rules=Map.copyOf(next);captures.clear();for(var player:List.copyOf(touched))update(player);}
    static void clear(){rules=Map.of();captures.clear();current.remove();for(var player:List.copyOf(touched))update(player);touched.clear();}
    private static CanvasPlayerObjects.Selection select(ServerPlayer player,ExternalRule rule){
        if(!rule.matchesPlayer(player.getUUID(),player.getGameProfile().getName()))return new CanvasPlayerObjects.Selection(null,Integer.MIN_VALUE,Map.of());
        var program=rule.playerObjects();var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,program.references());input.withPosition("actor",player);
        return program.select(input,ObjectStageData.get(player.getPersistentData(),program.flow()));
    }
    public static OptionalDouble read(ServerPlayer player,String key){var form=CanvasPlayerObjects.parse(key);var rule=rules.get(form.flow());var input=current.get();UUID selected=rule==null?null:input!=null&&input.player()==player?input.selected().get(form.flow()):select(player,rule).node();return OptionalDouble.of(form.node().equals(selected)?1:0);}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event){if(event.getEntity() instanceof ServerPlayer player&&(!rules.isEmpty()||touched.contains(player)))update(player);}
    @SubscribeEvent public static void clone(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event){var old=event.getOriginal().getPersistentData();if(old.contains(ObjectStageData.KEY))event.getEntity().getPersistentData().put(ObjectStageData.KEY,old.getCompound(ObjectStageData.KEY).copy());}
    public static void update(ServerPlayer player){
        var values=new HashMap<String,Double>();var priorities=new HashMap<String,Integer>();var conflicts=new HashSet<String>();
        for(var rule:rules.values()){
            var selected=select(player,rule);for(var attr:selected.attributes().entrySet()){
                int previous=priorities.getOrDefault(attr.getKey(),Integer.MIN_VALUE);
                if(!priorities.containsKey(attr.getKey())||selected.priority()>previous){values.put(attr.getKey(),attr.getValue());priorities.put(attr.getKey(),selected.priority());conflicts.remove(attr.getKey());}
                else if(selected.priority()==previous&&!Objects.equals(values.get(attr.getKey()),attr.getValue()))conflicts.add(attr.getKey());
            }
        }
        for(var entry:ATTRIBUTES.entrySet()){
            var instance=player.getAttribute(entry.getValue());if(instance==null)continue;
            var id=ResourceLocation.fromNamespaceAndPath("reality","player_object/"+entry.getKey());var previous=instance.getModifier(id);
            var value=conflicts.contains(entry.getKey())?null:values.get(entry.getKey());
            // Set the form's baseline; armor, potions and other mods keep their own modifiers.
            Double amount=value==null?null:value-instance.getBaseValue();
            if(amount==null){if(previous!=null)instance.removeModifier(id);}
            else if(previous==null||Double.compare(previous.amount(),amount)!=0){if(previous!=null)instance.removeModifier(id);instance.addTransientModifier(new AttributeModifier(id,amount,AttributeModifier.Operation.ADD_VALUE));}
        }
        if(player.getHealth()>player.getMaxHealth())player.setHealth(player.getMaxHealth());
        if(values.isEmpty())touched.remove(player);else touched.add(player);
    }
    private PlayerObjectRuntime(){}
}

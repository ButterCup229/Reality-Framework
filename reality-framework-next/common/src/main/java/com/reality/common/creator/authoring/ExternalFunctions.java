package com.reality.common.creator.authoring;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.BookContent;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ObjectText;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasTimer;
import com.google.gson.*;
import com.reality.core.event.EventType;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

final class ExternalFunctions {
    static final Set<String> SUPPORTED=Set.of("stack","name","book","eat","attack","durability","equipment","potion","use","use_air","sneak_use","attack_air","sneak_attack_air","drop","pickup","hurt","equip","unequip","interact","tick","place","peek");
    static EventType event(String ability){return switch(ability){
        case "eat"->EventType.ON_EAT_COMPLETE;case "attack"->EventType.ON_DAMAGE;case "key_press"->EventType.ON_KEY_PRESS;case "key_release"->EventType.ON_KEY_RELEASE;case "jump"->EventType.ON_JUMP;case "sneak_start"->EventType.ON_SNEAK_START;case "sneak_end"->EventType.ON_SNEAK_END;case "sprint_start"->EventType.ON_SPRINT_START;case "sprint_end"->EventType.ON_SPRINT_END;case "use"->EventType.ON_USE_COMPLETE;
        case "use_air"->EventType.ON_USE_AIR;case "sneak_use"->EventType.ON_SNEAK_USE;case "attack_air"->EventType.ON_ATTACK_AIR;case "sneak_attack_air"->EventType.ON_SNEAK_ATTACK_AIR;case "drop"->EventType.ON_DROP;case "pickup"->EventType.ON_PICKUP;
        case "hurt"->EventType.ON_DAMAGED;case "die"->EventType.ON_DEATH;case "equip"->EventType.ON_EQUIP;case "unequip"->EventType.ON_UNEQUIP;case "equipment_tick"->EventType.ON_EQUIPMENT_TICK;case "block_hit"->EventType.ON_BLOCK;
        case "interact"->EventType.ON_INTERACT;case "tick"->EventType.INTERVAL;case "sustain"->EventType.CONDITION_SUSTAINED;case "place"->EventType.ON_PLACE_COMPLETE;case "break"->EventType.ON_BREAK_COMPLETE;
        case "enter_range"->EventType.ON_ENTER_RANGE;case "leave_range"->EventType.ON_LEAVE_RANGE;case "change"->EventType.VARIABLE_CHANGED;
        case "potion_drink"->EventType.ON_POTION_DRINK;case "potion_hit"->EventType.ON_POTION_HIT;case "potion_pulse"->EventType.ON_POTION_PULSE;
        case "death_intercepted","day","join","leave_server","enter","leave","world_load","weather_change"->ExternalRule.eventType(ability);
        default->throw new IllegalArgumentException("此功能没有事件出口："+ability);
    };}
    static double number(JsonObject p,String key,double fallback){double v=p.has(key)?p.get(key).getAsDouble():fallback;if(!Double.isFinite(v))throw new IllegalArgumentException("功能参数必须有限："+key);return v;}
    static long integer(JsonObject p,String key,long fallback){try{return p.has(key)?p.get(key).getAsBigDecimal().longValueExact():fallback;}catch(RuntimeException e){throw new IllegalArgumentException("参数需要整数："+key,e);}}
    static CanvasTimer timer(JsonObject p){return new CanvasTimer(text(p,"timerMode","interval"),text(p,"timeUnit","tick"),integer(p,"interval",20),integer(p,"delay",0),integer(p,"repeat",0),Math.toIntExact(integer(p,"dayTime",0)),Math.toIntExact(integer(p,"windowStart",0)),Math.toIntExact(integer(p,"windowEnd",23999)));}
    static ItemBlueprint.Capabilities capabilities(List<JsonObject> functions){
        return capabilities(functions,Map.of());
    }
    static ItemBlueprint.Capabilities capabilities(List<JsonObject> functions,Map<String,com.reality.core.variable.VariableDefinition> definitions){
        return capabilities(functions,definitions,null,"");
    }
    static ItemBlueprint.Capabilities capabilities(List<JsonObject> functions,Map<String,com.reality.core.variable.VariableDefinition> definitions,VisualAssetReference model,String modelId){
        Integer maxStackSize=null;ItemBlueprint.Food food=null;Double damage=null;ItemBlueprint.Durability durability=null;ItemBlueprint.Equipment equipment=null;ItemBlueprint.Potion potion=null;CanvasPeek peek=null;BookContent book=null;var actions=new HashSet<String>();var seen=new HashSet<String>();
        for(var f:functions){String ability=text(f,"ability","");if(!SUPPORTED.contains(ability))throw new IllegalArgumentException("未接入此功能："+ability);
            if(!seen.add(ability))throw new IllegalArgumentException("同一对象重复挂载："+ability);
            var p=f.has("params")?f.getAsJsonObject("params"):new JsonObject();
            Set<String> keys=switch(ability){case "eat"->Set.of("food","saturation","useTicks","alwaysEdible","consumeItem");case "attack"->Set.of("damage");case "durability"->Set.of("durability","attackCost","breakCost");case "equipment"->Set.of("slot","armor","toughness","knockbackResistance","blocking","reduction","durabilityCost");case "potion"->Set.of("delivery","radius","duration","pulseTicks");case "tick"->Set.of("timerMode","timeUnit","interval","delay","repeat","dayTime","windowStart","windowEnd");default->Set.of();};
            if(ability.equals("stack"))keys=Set.of("maxStackSize");
            if(ability.equals("name"))keys=Set.of("displayName","description");
            if(ability.equals("book"))keys=Set.of("editable");
            if(!keys.containsAll(p.keySet()))throw new IllegalArgumentException("功能存在未支持参数："+ability);
            var equip=ability.equals("equipment")?new ItemBlueprint.Equipment(text(p,"slot","chest"),number(p,"armor",0),number(p,"toughness",0),number(p,"knockbackResistance",0),flag(p,"blocking",false),number(p,"reduction",1),number(p,"durabilityCost",1)):null;
            var brew=ability.equals("potion")?new ItemBlueprint.Potion(text(p,"delivery","splash"),number(p,"radius",4),Math.toIntExact(integer(p,"duration",600)),Math.toIntExact(integer(p,"pulseTicks",20))):null;
            var view=ability.equals("peek")?ExternalPeekCompiler.parse(f,definitions,model,modelId):null;
            if(!flag(f,"enabled",true))continue;if(!Set.of("name","stack").contains(ability))actions.add(ability);
            switch(ability){
                case "stack"->maxStackSize=Math.toIntExact(integer(p,"maxStackSize",64));
                case "eat"->{if(!p.has("food"))throw new IllegalArgumentException("食用能力缺少饱食度");food=new ItemBlueprint.Food(Math.toIntExact(integer(p,"food",6)),(float)number(p,"saturation",0),Math.toIntExact(integer(p,"useTicks",32)),flag(p,"alwaysEdible",false),flag(p,"consumeItem",true));}
                case "attack"->{damage=number(p,"damage",2);if(!Float.isFinite(damage.floatValue()))throw new IllegalArgumentException("攻击伤害超出游戏可表示范围");}
                case "durability"->durability=new ItemBlueprint.Durability(number(p,"durability",100),number(p,"attackCost",1),number(p,"breakCost",1));
                case "tick"->timer(p);
                case "equipment"->equipment=equip;
                case "potion"->potion=brew;
                case "peek"->peek=view;
                case "name"->new ObjectText(text(p,"displayName",""),text(p,"description",""));
                case "book"->{var pages=new ArrayList<String>();if(f.has("pages"))for(var raw:f.getAsJsonArray("pages")){if(!raw.isJsonPrimitive()||!raw.getAsJsonPrimitive().isString())throw new IllegalArgumentException("书籍正文必须为文本");pages.add(raw.getAsString());}else pages.add("");book=new BookContent(pages,flag(p,"editable",false));}
            }
        }
        return new ItemBlueprint.Capabilities(food,damage,durability,actions,equipment,potion,peek,book,null,maxStackSize);
    }
}

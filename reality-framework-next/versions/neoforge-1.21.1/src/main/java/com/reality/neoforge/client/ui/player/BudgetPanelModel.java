package com.reality.neoforge.client.ui.player;

import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import java.util.*;

/** Unavailable pins stay removable, without inventing a zero balance or persisting server data. */
public final class BudgetPanelModel {
    public record Row(CanvasBudgetDisplay.Key key,CanvasBudgetDisplay current){
        public String name(){return current==null?"已固定 · 来源暂不可见":current.name();}
        public String sourceName(){return current!=null?current.sourceName():switch(key.kind()){
            case "item"->"原物品";case "block"->"原方块";case "entity"->"原生物";default->"原规则";
        }+" · "+key.source().toString().substring(0,8)+" · "+key.binding();}
        public boolean shared(){return current!=null&&current.shared();}
        public boolean ready(){return current!=null&&current.ready();}
        public String formatted(){return current==null?"暂无可读值":current.formatted();}
        public String detail(){return current==null?"可取消固定；不会删除对象或储量":(shared()?"共用":"个人")+" · "+(ready()?"储量足够":"储量不足");}
    }
    public static List<Row> rows(List<CanvasBudgetDisplay> current,List<String> pinned,String query){
        var result=new LinkedHashMap<CanvasBudgetDisplay.Key,Row>();for(var row:current)result.put(row.key(),new Row(row.key(),row));
        for(String pin:pinned){var key=CanvasBudgetDisplay.Key.fromPin(pin);result.putIfAbsent(key,new Row(key,null));}
        String q=query.toLowerCase(Locale.ROOT);return result.values().stream().filter(r->(r.name()+" "+r.sourceName()).toLowerCase(Locale.ROOT).contains(q)).toList();
    }
    private BudgetPanelModel(){}
}

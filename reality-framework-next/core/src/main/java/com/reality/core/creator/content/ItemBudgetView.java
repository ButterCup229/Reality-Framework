package com.reality.core.creator.content;

import com.reality.core.creator.trigger.CanvasBudgetView;

import java.util.Objects;
import java.util.UUID;

/** Opaque content identity and selected object only. No balance, conditions or action history. */
public record ItemBudgetView(Key key,boolean remove,boolean ready,UUID node) {
    public static boolean validHash(String value){if(value==null||value.length()!=64)return false;for(int i=0;i<64;i++){char c=value.charAt(i);if(!(c>='a'&&c<='f'||c>='0'&&c<='9'))return false;}return true;}
    public record Key(UUID physical,UUID template,String configuration,String revision,ItemBlueprint.Form form) {
        public Key {
            Objects.requireNonNull(physical);Objects.requireNonNull(template);Objects.requireNonNull(form);
            if(configuration==null||!configuration.isEmpty()&&!validHash(configuration)||!validHash(revision))throw new IllegalArgumentException("物品显示配置身份无效");
            if(!configuration.isEmpty()&&!configuration.equals(revision))throw new IllegalArgumentException("单件显示必须属于其不可变配置");
        }
    }
    public ItemBudgetView {
        Objects.requireNonNull(key);
        if(remove&&(ready||node!=null)||!ready&&node!=null)throw new IllegalArgumentException("物品显示状态无效");
    }
    public ItemBlueprint.Resolved resolve(ItemBlueprint item){
        var canvas=CanvasBudgetView.canvas(item,key.form());
        if(remove||!ready||!key.template().equals(item.id())||!CanvasBudgetView.serverSelected(canvas))return CanvasBudgetView.pending(item.name(),item.description());
        return CanvasBudgetView.selected(canvas,node,item.name(),item.description());
    }
}

package com.reality.core.creator.trigger;

import com.reality.core.id.VariableId;
import java.math.BigDecimal;
import java.util.*;

/** Explicitly authorized presentation only. No clock, action progress or other player's balance. */
public record CanvasBudgetDisplay(Key key,String sourceName,String name,boolean shared,double balance,double capacity,boolean ready) {
    public static final int MAX_ENTRIES=256;
    private static final java.util.regex.Pattern DISPLAY_CONTROLS=java.util.regex.Pattern.compile("[\\p{Cc}§]");
    public record Key(String kind,UUID source,String binding) {
        public Key {
            if(!Set.of("item","block","entity","rule").contains(kind))throw new IllegalArgumentException("未知储量显示来源");
            Objects.requireNonNull(source);VariableId.parse(binding);
            if(binding.length()>160)throw new IllegalArgumentException("储量引用过长");
        }
        public String pin(){return kind+"|"+source+"|"+binding;}
        public static Key fromPin(String pin){
            if(pin==null||pin.length()>220)throw new IllegalArgumentException("储量显示设置无效");
            var parts=pin.split("\\|",-1);if(parts.length!=3)throw new IllegalArgumentException("储量显示设置无效");
            var result=new Key(parts[0],UUID.fromString(parts[1]),parts[2]);
            if(!result.pin().equals(pin))throw new IllegalArgumentException("储量显示身份不是标准格式");
            return result;
        }
    }
    public CanvasBudgetDisplay {
        Objects.requireNonNull(key);
        text(sourceName,160);text(name,80);
        if(!Double.isFinite(balance)||!Double.isFinite(capacity)||balance<0||capacity<=0||balance>capacity)
            throw new IllegalArgumentException("公开储量须是有效的当前值及上限");
    }
    public static CanvasBudgetDisplay of(String kind,UUID source,String sourceName,CanvasTimeBudgetBinding binding,CanvasTimeBudget.State state){
        if(!binding.playerVisible())throw new IllegalArgumentException("作者未授权公开此储量");
        return new CanvasBudgetDisplay(new Key(kind,source,binding.id()),shortName(sourceName,160),shortName(binding.name(),80),
                binding.value().scope().equals("shared"),state.balance().doubleValue(),binding.value().capacity(),binding.value().ready(state));
    }
    public static String shortName(String value,int limit){
        String clean=value==null?"":DISPLAY_CONTROLS.matcher(value).replaceAll("").trim();
        if(clean.isEmpty())clean="未命名来源";
        return clean.length()<=limit?clean:clean.substring(0,limit-1)+"…";
    }
    private static void text(String value,int max){
        if(value==null||value.isBlank()||value.length()>max||value.codePoints().anyMatch(c->Character.isISOControl(c)||c=='§'))
            throw new IllegalArgumentException("储量显示名称无效");
    }
    public String formatted(){return number(balance)+" / "+number(capacity);}
    private static String number(double value){
        return value!=0&&(Math.abs(value)<.001||Math.abs(value)>=1_000_000_000)
                ?String.format(Locale.ROOT,"%.4g",value):BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
    public static List<CanvasBudgetDisplay> validate(List<CanvasBudgetDisplay> entries){
        var copy=List.copyOf(entries);if(copy.size()>MAX_ENTRIES)throw new IllegalArgumentException("储量显示超过容量");
        var seen=new HashSet<Key>();for(var entry:copy)if(!seen.add(entry.key()))throw new IllegalArgumentException("重复储量显示身份");
        return copy;
    }
}

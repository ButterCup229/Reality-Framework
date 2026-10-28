package com.reality.common.creator.variables;

import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import java.util.*;

/** Read-only diagnostic rows: missing membership is not the definition's default and not zero. */
public final class VariableInspection {
    public record Row(VariableId id,String name,Double base,Double effective) {
        public String text(){return name+" ["+id+"]："+(base==null?"未绑定（不存在）":"基础值="+base+"；当前生效值="+effective);}
    }
    public static List<Row> read(Collection<VariableDefinition> definitions,VariableDomain domain,Map<VariableId,Double> base,Map<VariableId,Double> effective,String query){
        var available=new TreeMap<String,VariableDefinition>();
        for(var d:definitions)if(d.domain()==domain||d.domain()==VariableDomain.LEGACY)available.put(d.id().toString(),d);
        var ids=new TreeSet<String>(available.keySet());for(var id:base.keySet())ids.add(id.toString());
        if(query!=null&&!query.isBlank()){
            String key=query.trim();
            if(ids.contains(key))ids=new TreeSet<>(Set.of(key));
            else{var matches=available.values().stream().filter(d->d.displayName().equals(key)).map(d->d.id().toString()).toList();
                if(matches.isEmpty())throw new IllegalArgumentException("这个分区没有该数值："+key+"；可先省略名称列出数值");
                if(matches.size()>1)throw new IllegalArgumentException("数值名称重复，请使用完整 ID："+String.join("、",matches));ids=new TreeSet<>(matches);
            }
        }
        var rows=new ArrayList<Row>();for(String key:ids){var id=VariableId.parse(key);var d=available.get(key);rows.add(new Row(id,d==null?"未找到定义":d.displayName(),base.get(id),base.containsKey(id)?effective.getOrDefault(id,base.get(id)):null));}return List.copyOf(rows);
    }
    private VariableInspection(){}
}

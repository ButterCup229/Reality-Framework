package com.reality.core.creator.script;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Authored source plus explicit authority; raw database IDs are never rewritten in JavaScript. */
public record CanvasJavaScript(UUID id,String source,Map<String,Access> permissions) {
    public static final Set<String> ROLES=Set.of("actor","target","observer","world","self");
    public record Binding(String canonicalId,VariableDomain domain) {
        public Binding { canonicalId=VariableId.parse(canonicalId).toString();Objects.requireNonNull(domain); }
    }
    public record Access(Map<String,Binding> variables,Set<String> read,Set<String> write,
                         Set<String> nativeStatuses,Set<String> buffs) {
        /** Progress signatures must not depend on Map/Set hash iteration after JSON reload. */
        @Override public String toString(){return "Access[variables="+new TreeMap<>(variables)+", read="+new TreeSet<>(read)+", write="+new TreeSet<>(write)+", nativeStatuses="+new TreeSet<>(nativeStatuses)+", buffs="+new TreeSet<>(buffs)+"]";}
        public static final Access NONE=new Access(Map.of(),Set.of(),Set.of(),Set.of(),Set.of());
        public Access {
            variables=Map.copyOf(variables);read=ids(read,512,false);write=ids(write,512,false);
            nativeStatuses=ids(nativeStatuses,128,true);buffs=ids(buffs,128,true);
            var authorized=new HashSet<>(read);authorized.addAll(write);
            if(!variables.keySet().equals(authorized))throw new IllegalArgumentException("代码数值映射必须精确对应读取 / 写入权限");
            var canonical=new HashSet<String>();
            for(var binding:variables.values())if(!canonical.add(binding.canonicalId()))throw new IllegalArgumentException("代码权限存在重复规范数值身份");
        }
        private static Set<String> ids(Set<String> values,int limit,boolean namespaced) {
            var result=Set.copyOf(values);if(result.size()>limit)throw new IllegalArgumentException("代码权限超过容量");
            for(String value:result)if(value.isBlank()||value.length()>128||namespaced&&!value.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))throw new IllegalArgumentException("代码权限身份无效");
            return result;
        }
    }
    public CanvasJavaScript {
        Objects.requireNonNull(id);Objects.requireNonNull(source);permissions=Map.copyOf(permissions);
        if(source.isBlank()||source.length()>16384)throw new IllegalArgumentException("JavaScript 启用版本不能为空且最多 16384 字符");
        if(!ROLES.containsAll(permissions.keySet()))throw new IllegalArgumentException("未知代码角色");
        for(var entry:permissions.entrySet()) {
            String role=entry.getKey();var access=entry.getValue();
            if(Set.of("world","self").contains(role)&&!access.nativeStatuses().isEmpty())throw new IllegalArgumentException("原版状态需要玩家 / 生物角色");
            for(var binding:access.variables().values()) {
                boolean valid=switch(role){case "world"->binding.domain()==VariableDomain.WORLD;case "self"->Set.of(VariableDomain.ITEM,VariableDomain.BLOCK,VariableDomain.ENTITY).contains(binding.domain());case "target"->binding.domain()==VariableDomain.PLAYER||binding.domain()==VariableDomain.ENTITY;default->binding.domain()==VariableDomain.PLAYER;};
                if(!valid)throw new IllegalArgumentException("代码角色与数值分区不符");
            }
        }
    }
    public Access permissions(String role){return permissions.getOrDefault(role,Access.NONE);}
    @Override public String toString(){return "CanvasJavaScript[id="+id+", source="+source+", permissions="+new TreeMap<>(permissions)+"]";}
    /** Permissions are explicit dependencies, including write-only binding presence. */
    public List<StudioDataInput> references(){
        var result=new LinkedHashSet<StudioDataInput>();
        permissions.forEach((role,access)->access.variables().values().forEach(b->result.add(
                StudioDataInput.variable(subject(role,b.domain()),b.canonicalId()))));
        return List.copyOf(result);
    }
    public static StudioDataInput.Subject subject(String role,VariableDomain domain){
        return new StudioDataInput.Subject(domain,switch(role){case "actor"->StudioDataInput.Role.ACTOR;case "target"->StudioDataInput.Role.TARGET;case "observer"->StudioDataInput.Role.OBSERVER;case "self","world"->StudioDataInput.Role.DEFAULT;default->throw new IllegalArgumentException("未知代码角色");});
    }
}

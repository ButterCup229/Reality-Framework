package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Private, persistent trigger credit. It is not a database variable or a timer. */
public record CanvasTriggerQuota(UUID id,String scope,int minimum,int capacity,int initial,String reset) {
    public static final String PREFIX="reality:trigger_quota/";
    public CanvasTriggerQuota(UUID id,String scope,int capacity,int initial,String reset){this(id,scope,0,capacity,initial,reset);}
    public CanvasTriggerQuota {
        Objects.requireNonNull(id);
        if(!Set.of("player","shared").contains(scope)||minimum<0||capacity<minimum||initial<minimum||initial>capacity
                ||!Set.of("keep","login","server","session").contains(reset))throw new IllegalArgumentException("触发次数配置无效");
    }
    public String key(){return PREFIX+id+"/"+scope+"/"+minimum+"/"+capacity+"/"+initial+"/"+reset;}
    public static boolean input(StudioDataInput ref){return ref.kind()==StudioDataInput.Kind.BUILTIN&&ref.key().startsWith(PREFIX);}
    public static CanvasTriggerQuota parse(String key){
        if(key==null||!key.startsWith(PREFIX))throw new IllegalArgumentException("触发次数引用无效");
        var p=key.substring(PREFIX.length()).split("/",-1);if(p.length!=6)throw new IllegalArgumentException("触发次数引用无效");
        var q=new CanvasTriggerQuota(UUID.fromString(p[0]),p[1],Integer.parseInt(p[2]),Integer.parseInt(p[3]),Integer.parseInt(p[4]),p[5]);
        if(!q.key().equals(key))throw new IllegalArgumentException("触发次数引用格式无效");return q;
    }
    public StudioDataInput.Subject subject(){return new StudioDataInput.Subject(scope.equals("player")?VariableDomain.PLAYER:VariableDomain.WORLD,scope.equals("player")?StudioDataInput.Role.ACTOR:null);}
    public CanvasEventProgram.Effect effect(String operation,int amount,String source){return new CanvasEventProgram.Effect(operation,subject().domain(),key(),amount,0,null,source,subject().role());}
    public static List<CanvasTriggerQuota> of(CanvasEventProgram.Node node){return node.tests().stream().flatMap(t->t.left().references().stream()).filter(CanvasTriggerQuota::input).map(r->parse(r.key())).distinct().toList();}
}

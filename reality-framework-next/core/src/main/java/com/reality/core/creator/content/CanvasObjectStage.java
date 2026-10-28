package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Private physical-instance stage. It is not a creator database variable. */
public record CanvasObjectStage(UUID flow, UUID node) {
    public static final String PREFIX="object_stage:";
    public CanvasObjectStage {Objects.requireNonNull(flow);Objects.requireNonNull(node);}
    public String key(){return PREFIX+flow+":"+node;}
    public static CanvasObjectStage parse(String key){
        if(key==null||!key.startsWith(PREFIX))throw new IllegalArgumentException("对象阶段身份无效");
        String[] ids=key.substring(PREFIX.length()).split(":",-1);
        if(ids.length!=2)throw new IllegalArgumentException("对象阶段身份无效");
        return new CanvasObjectStage(UUID.fromString(ids[0]),UUID.fromString(ids[1]));
    }
    public StudioDataInput input(VariableDomain domain){return StudioDataInput.builtin(domain,key());}
    public static boolean input(StudioDataInput input){
        if(input.kind()!=StudioDataInput.Kind.BUILTIN||!input.key().startsWith(PREFIX))return false;
        parse(input.key());return input.source()==VariableDomain.ITEM&&input.role()==null;
    }
    public OptionalDouble read(UUID current){return OptionalDouble.of(node.equals(current==null?flow:current)?1:0);}
}

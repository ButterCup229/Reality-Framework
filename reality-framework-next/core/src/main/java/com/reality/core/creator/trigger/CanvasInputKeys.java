package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Portable GLFW keyboard identifiers, without a dependency on the game or GLFW. */
public final class CanvasInputKeys {
    public static final String INPUT="reality_input_key";
    public static final StudioDataInput REFERENCE=StudioDataInput.builtin(VariableDomain.PLAYER,INPUT);
    public static boolean keyEvent(EventType event){return event==EventType.ON_KEY_PRESS||event==EventType.ON_KEY_RELEASE;}
    public static boolean playerEvent(EventType event){return keyEvent(event)||event==EventType.ON_JUMP||event==EventType.ON_SNEAK_START||event==EventType.ON_SNEAK_END||event==EventType.ON_SPRINT_START||event==EventType.ON_SPRINT_END;}
    public static boolean usesPlayerInput(CanvasEventProgram p){return (p.combination()==null?List.of(p.event()):p.combination().events()).stream().anyMatch(CanvasInputKeys::playerEvent);}
    public static boolean valid(int code){return code==32||code==39||code>=44&&code<=57||code==59||code==61||code>=65&&code<=93||code==96||code==161||code==162||code>=256&&code<=269||code>=280&&code<=284||code>=290&&code<=314||code>=320&&code<=336||code>=340&&code<=348;}
    public static Set<Integer> of(Collection<CanvasEventProgram> programs){
        var result=new TreeSet<Integer>();
        for(var p:programs){add(result,p.combination());if(p.sequence()!=null)for(var stage:p.sequence().stages())add(result,stage.input());}
        return Set.copyOf(result);
    }
    private static void add(Set<Integer> keys,CanvasEventCombination c){if(c!=null&&c.keyCode()!=null)keys.add(c.keyCode());}
    private CanvasInputKeys(){}
}

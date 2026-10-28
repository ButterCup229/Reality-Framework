package com.reality.core.creator.player;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Target filters never read the actor as an implicit target and never grant variables. */
public record CanvasBehaviorTargets(Group whitelist,Group blacklist) {
    public static final Group EMPTY=new Group(false,List.of(),List.of(),true);
    public static final CanvasBehaviorTargets NONE=new CanvasBehaviorTargets(EMPTY,EMPTY);
    public record Group(boolean enabled,List<String> ids,List<CanvasItemProgram.Test> tests,boolean all){
        public Group{
            ids=List.copyOf(ids);tests=List.copyOf(tests);
            if(ids.size()>128||tests.size()>32||new HashSet<>(ids).size()!=ids.size()
                    ||ids.stream().anyMatch(id->id.length()>256||!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")))
                throw new IllegalArgumentException("目标名单 ID 无效、重复或过多");
            for(var test:tests)for(var input:List.of(test.left(),test.right()))for(var ref:input.references())
                if(ref.kind()!=StudioDataInput.Kind.VARIABLE||ref.source()!=VariableDomain.PLAYER||ref.role()!=StudioDataInput.Role.TARGET)
                    throw new IllegalArgumentException("目标名单只能读取实际目标玩家的数值");
        }
        public boolean matches(Set<String> targetIds,StudioDataInput.Context input){
            if(!enabled||ids.isEmpty()&&tests.isEmpty())return false;
            return (ids.isEmpty()||ids.stream().anyMatch(targetIds::contains))
                    &&(tests.isEmpty()||Boolean.TRUE.equals(CanvasItemProgram.test(tests,all,input)));
        }
    }
    public CanvasBehaviorTargets{whitelist=whitelist==null?EMPTY:whitelist;blacklist=blacklist==null?EMPTY:blacklist;}
    public boolean configured(){return whitelist.enabled()||blacklist.enabled();}
    public boolean decide(boolean fallback,Set<String> ids,StudioDataInput.Context input){
        if(blacklist.matches(ids,input))return false;
        return whitelist.enabled()?whitelist.matches(ids,input):fallback;
    }
    public List<StudioDataInput> references(){
        var result=new LinkedHashSet<StudioDataInput>();
        for(var group:List.of(whitelist,blacklist))if(group.enabled())for(var test:group.tests()){
            result.addAll(test.left().references());result.addAll(test.right().references());
        }
        return List.copyOf(result);
    }
    public Set<String> ids(){var result=new LinkedHashSet<String>();for(var group:List.of(whitelist,blacklist))if(group.enabled())result.addAll(group.ids());return Set.copyOf(result);}
}

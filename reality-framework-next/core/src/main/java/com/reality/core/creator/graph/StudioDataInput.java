package com.reality.core.creator.graph;

import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.trigger.CanvasConditionGates;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTriggerQuota;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Numeric data flow independent of Minecraft, a particular item, or a particular seed. */
public record StudioDataInput(Kind kind, VariableDomain source, String key, double constant,
                              List<StudioDataInput> inputs, Role role) {
    public enum Kind { CONSTANT, VARIABLE, BUILTIN, TIMER, RANDOM, ADD, SUBTRACT, MULTIPLY, DIVIDE, MIN, MAX }
    public enum Role { DEFAULT, ACTOR, OBSERVER, TARGET }
    public record Subject(VariableDomain domain,Role role){
        public Subject{Objects.requireNonNull(domain);role=role==null?Role.DEFAULT:role;
            if(role!=Role.DEFAULT&&domain!=VariableDomain.PLAYER&&!(role==Role.TARGET&&domain==VariableDomain.ENTITY))throw new IllegalArgumentException("角色与数值分区不符");}
    }
    private static final Map<VariableDomain,Map<Role,Subject>> SUBJECTS=subjects();
    private static Map<VariableDomain,Map<Role,Subject>> subjects(){var result=new EnumMap<VariableDomain,Map<Role,Subject>>(VariableDomain.class);for(var domain:VariableDomain.values()){var roles=new EnumMap<Role,Subject>(Role.class);for(var role:Role.values())if(role==Role.DEFAULT||domain==VariableDomain.PLAYER||domain==VariableDomain.ENTITY&&role==Role.TARGET)roles.put(role,new Subject(domain,role));result.put(domain,Map.copyOf(roles));}return Map.copyOf(result);}
    public StudioDataInput(Kind kind,VariableDomain source,String key,double constant,List<StudioDataInput> inputs){this(kind,source,key,constant,inputs,null);}
    public Subject subject(){return SUBJECTS.get(source).get(role==null?Role.DEFAULT:role);}
    public boolean contextAvailable(Context context){if(kind==Kind.VARIABLE||kind==Kind.BUILTIN||kind==Kind.TIMER)return context.available(subject());for(var input:inputs)if(!input.contextAvailable(context))return false;return true;}
    @Override public String toString(){return "StudioDataInput[kind="+kind+", source="+source+", key="+key+", constant="+constant+", inputs="+inputs+(role==null?"":", role="+role)+"]";}
    public interface Context {
        /** Null means live evaluation; UNKNOWN is a cached unavailable subject. */
        default CanvasConditionGates.Verdict condition(UUID program,int node){return null;}
        /** Pure/unit contexts have no dispatcher. Native automatic dispatch supplies the
         * exact observed source IDs; a different clock or region is not this input. */
        default boolean eventSource(UUID id){return true;}
        default CanvasRegion.Position position(String subject){return null;}
        boolean available(VariableDomain source);
        OptionalDouble variable(VariableDomain source, VariableId id);
        OptionalDouble builtin(VariableDomain source, String key);
        default OptionalDouble timer(Subject source,VariableId id){return OptionalDouble.empty();}
        /** Only accepted event evaluation supplies cached random samples in [0,100). */
        default OptionalDouble random(String key){return OptionalDouble.empty();}
        // A legacy player context is its actor, never an implicit target or observer.
        default boolean available(Subject source){return (source.role()==Role.DEFAULT||source.role()==Role.ACTOR)&&available(source.domain());}
        default OptionalDouble variable(Subject source,VariableId id){return available(source)?variable(source.domain(),id):OptionalDouble.empty();}
        default OptionalDouble builtin(Subject source,String key){return available(source)?builtin(source.domain(),key):OptionalDouble.empty();}
    }
    public StudioDataInput {
        Objects.requireNonNull(kind); Objects.requireNonNull(source); Objects.requireNonNull(key);
        if(role==Role.DEFAULT)role=null; // Keep omitted legacy JSON fields and pending-wait signatures stable.
        new Subject(source,role);
        if(role!=null&&kind!=Kind.VARIABLE&&kind!=Kind.BUILTIN&&kind!=Kind.TIMER)throw new IllegalArgumentException("只有数据引用可指定角色");
        inputs=List.copyOf(inputs);
        if(!Double.isFinite(constant)||key.length()>256)throw new IllegalArgumentException("数据输入无效");
        int expected=kind.ordinal()>=Kind.ADD.ordinal()?2:0;
        if(inputs.size()!=expected)throw new IllegalArgumentException("计算需要两个输入；数据来源不接受输入");
        if(kind==Kind.VARIABLE||kind==Kind.TIMER)VariableId.parse(key);
        if(kind==Kind.RANDOM&&(source!=VariableDomain.WORLD||key.isBlank()))throw new IllegalArgumentException("随机样本身份无效");
        if(kind==Kind.BUILTIN&&key.startsWith(PlayerIdentity.INPUT_PREFIX)){if(source!=VariableDomain.PLAYER||key.length()==PlayerIdentity.INPUT_PREFIX.length())throw new IllegalArgumentException("玩家身份引用无效");key=PlayerIdentity.INPUT_PREFIX+PlayerIdentity.normalize(key.substring(PlayerIdentity.INPUT_PREFIX.length()));}
        if(kind==Kind.BUILTIN&&key.startsWith(CanvasTriggerQuota.PREFIX)){var q=CanvasTriggerQuota.parse(key);if(!q.subject().equals(new Subject(source,role)))throw new IllegalArgumentException("触发次数归属不符");}
        if(kind==Kind.BUILTIN&&key.isBlank())throw new IllegalArgumentException("请选择原版属性");
        if(size(inputs,0)>128)throw new IllegalArgumentException("数据计算超过安全复杂度");
    }
    private static int size(List<StudioDataInput> values,int depth){
        if(depth>16)throw new IllegalArgumentException("数据计算嵌套过深");
        int count=1;for(var v:values)count+=size(v.inputs,depth+1);return count;
    }
    public static StudioDataInput constant(double value){return new StudioDataInput(Kind.CONSTANT,VariableDomain.WORLD,"",value,List.of());}
    public static StudioDataInput random(String key){return new StudioDataInput(Kind.RANDOM,VariableDomain.WORLD,key,0,List.of());}
    public static StudioDataInput variable(VariableDomain source,String id){return new StudioDataInput(Kind.VARIABLE,source,id,0,List.of());}
    public static StudioDataInput variable(Subject source,String id){return new StudioDataInput(Kind.VARIABLE,source.domain(),id,0,List.of(),source.role());}
    public static StudioDataInput builtin(VariableDomain source,String key){return new StudioDataInput(Kind.BUILTIN,source,key,0,List.of());}
    public static StudioDataInput builtin(Subject source,String key){return new StudioDataInput(Kind.BUILTIN,source.domain(),key,0,List.of(),source.role());}
    public static StudioDataInput timer(Subject source,String id){return new StudioDataInput(Kind.TIMER,source.domain(),id,0,List.of(),source.role());}
    public static StudioDataInput calculate(Kind kind,StudioDataInput a,StudioDataInput b){return new StudioDataInput(kind,VariableDomain.WORLD,"",0,List.of(a,b));}
    public OptionalDouble read(Context context){
        if(kind==Kind.CONSTANT)return OptionalDouble.of(constant);
        if(kind==Kind.RANDOM)return finite(context.random(key));
        if(kind==Kind.VARIABLE||kind==Kind.BUILTIN||kind==Kind.TIMER){
            var subject=subject();if(!context.available(subject))return OptionalDouble.empty();
            return finite(kind==Kind.VARIABLE?context.variable(subject,VariableId.parse(key)):kind==Kind.TIMER?context.timer(subject,VariableId.parse(key)):context.builtin(subject,key));
        }
        var a=inputs.get(0).read(context);var b=inputs.get(1).read(context);
        if(a.isEmpty()||b.isEmpty())return OptionalDouble.empty();
        double x=a.getAsDouble(),y=b.getAsDouble();
        if(kind==Kind.DIVIDE&&y==0)return OptionalDouble.empty();
        return finite(OptionalDouble.of(switch(kind){
            case ADD->x+y;case SUBTRACT->x-y;case MULTIPLY->x*y;case DIVIDE->x/y;case MIN->Math.min(x,y);case MAX->Math.max(x,y);
            default->throw new IllegalStateException();
        }));
    }
    private static OptionalDouble finite(OptionalDouble value){return value.isPresent()&&Double.isFinite(value.getAsDouble())?value:OptionalDouble.empty();}
    public List<StudioDataInput> references(){
        var result=new ArrayList<StudioDataInput>();if(kind==Kind.VARIABLE||kind==Kind.BUILTIN||kind==Kind.TIMER)result.add(this);
        inputs.forEach(i->result.addAll(i.references()));return List.copyOf(result);
    }
}

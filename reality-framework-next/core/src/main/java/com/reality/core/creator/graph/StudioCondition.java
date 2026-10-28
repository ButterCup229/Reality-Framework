package com.reality.core.creator.graph;

import com.reality.core.rule.condition.ComparisonOperator;
import java.util.*;

/** Missing context is unknown, not numeric zero and not logical false that NOT may invert. */
public record StudioCondition(UUID id, Kind kind, StudioDataInput left, ComparisonOperator operator,
                              StudioDataInput right, List<StudioCondition> children) {
    public enum Kind { COMPARE, HAS, NOT_HAS, ALL, ANY, NOT }
    public enum Verdict { YES, NO, UNAVAILABLE }
    public record Trace(UUID id,Verdict verdict,String detail) {}
    public StudioCondition {
        Objects.requireNonNull(id);Objects.requireNonNull(kind);Objects.requireNonNull(left);
        Objects.requireNonNull(operator);Objects.requireNonNull(right);children=List.copyOf(children);
        if(children.size()>32)throw new IllegalArgumentException("条件组超过安全容量");
        if(kind==Kind.NOT&&children.size()!=1)throw new IllegalArgumentException("取反需要一个条件");
        if(kind.ordinal()<Kind.ALL.ordinal()&&!children.isEmpty())throw new IllegalArgumentException("单个条件不能嵌套子条件");
        if((kind==Kind.HAS||kind==Kind.NOT_HAS)&&left.kind()!=StudioDataInput.Kind.VARIABLE)
            throw new IllegalArgumentException("拥有条件需要选择自定义数值");
        checkTree(children,new HashSet<>(Set.of(id)),0);
    }
    private static void checkTree(List<StudioCondition> children,Set<UUID> ids,int depth){
        if(depth>12||ids.size()>128)throw new IllegalArgumentException("条件图超过安全复杂度");
        for(var c:children){if(!ids.add(c.id))throw new IllegalArgumentException("重复条件身份");checkTree(c.children,ids,depth+1);}
    }
    public static StudioCondition compare(StudioDataInput left,ComparisonOperator op,StudioDataInput right){return new StudioCondition(UUID.randomUUID(),Kind.COMPARE,left,op,right,List.of());}
    public static StudioCondition group(Kind kind,List<StudioCondition> children){return new StudioCondition(UUID.randomUUID(),kind,StudioDataInput.constant(0),ComparisonOperator.EQUAL,StudioDataInput.constant(0),children);}
    public Verdict evaluate(StudioDataInput.Context context,List<Trace> trace){
        Verdict verdict;String detail;
        if(kind==Kind.ALL||kind==Kind.ANY||kind==Kind.NOT){
            var values=children.stream().map(c->c.evaluate(context,trace)).toList();
            if(values.isEmpty())verdict=Verdict.UNAVAILABLE;
            else if(kind==Kind.NOT)verdict=switch(values.getFirst()){case YES->Verdict.NO;case NO->Verdict.YES;case UNAVAILABLE->Verdict.UNAVAILABLE;};
            else if(kind==Kind.ALL)verdict=values.contains(Verdict.NO)?Verdict.NO:values.contains(Verdict.UNAVAILABLE)?Verdict.UNAVAILABLE:Verdict.YES;
            else verdict=values.contains(Verdict.YES)?Verdict.YES:values.contains(Verdict.UNAVAILABLE)?Verdict.UNAVAILABLE:Verdict.NO;
            detail=kind+" / "+values.size();
        }else if(kind==Kind.HAS||kind==Kind.NOT_HAS){
            boolean available=context.available(left.subject());boolean exists=left.read(context).isPresent();
            verdict=!available?Verdict.UNAVAILABLE:(kind==Kind.HAS?exists:!exists)?Verdict.YES:Verdict.NO;
            detail=!available?"当前场景没有此来源":exists?"已拥有":"未拥有";
        }else{
            var a=left.read(context);var b=right.read(context);
            verdict=a.isEmpty()||b.isEmpty()?Verdict.UNAVAILABLE:operator.test(a.getAsDouble(),b.getAsDouble())?Verdict.YES:Verdict.NO;
            detail=a.isEmpty()||b.isEmpty()?"输入不存在或计算不可用":a.getAsDouble()+" "+operator.symbol()+" "+b.getAsDouble();
        }
        trace.add(new Trace(id,verdict,detail));return verdict;
    }
    public List<StudioDataInput> references(){var list=new ArrayList<StudioDataInput>();list.addAll(left.references());list.addAll(right.references());children.forEach(c->list.addAll(c.references()));return List.copyOf(list);}
}

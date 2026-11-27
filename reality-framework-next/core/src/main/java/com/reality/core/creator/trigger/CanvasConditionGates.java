package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Dependency-driven, immutable verdicts for database checks upstream of triggers.
 * Positions, native attributes, random values and clocks are deliberately live. */
public final class CanvasConditionGates {
    public enum Verdict { PASS, FAIL, UNKNOWN;
        public Boolean value(){return this==UNKNOWN?null:this==PASS;}
        static Verdict of(Boolean value){return value==null?UNKNOWN:value?PASS:FAIL;}
    }
    private final CanvasEventProgram program;
    private final Set<Integer> checks;
    private final Set<StudioDataInput> references;
    public CanvasConditionGates(CanvasEventProgram program){
        this.program=program;var nodes=program.nodes();var upstream=new BitSet(nodes.size());
        for(int i=nodes.size()-1;i>=0;i--){var n=nodes.get(i);if(n.trigger()||n.outputs().stream().anyMatch(e->upstream.get(e.target())))upstream.set(i);}
        var selected=new LinkedHashSet<Integer>();var refs=new LinkedHashSet<StudioDataInput>();
        for(int i=0;i<nodes.size();i++){var n=nodes.get(i);
            if(upstream.get(i)&&!n.trigger()&&n.region()==null&&n.effect()==null&&n.script()==null&&!n.tests().isEmpty()
                    &&n.tests().stream().allMatch(t->stable(t.left())&&(Set.of("has","missing").contains(t.operator())||stable(t.right())))){
                selected.add(i);for(var t:n.tests()){refs.addAll(t.left().references());if(!Set.of("has","missing").contains(t.operator()))refs.addAll(t.right().references());}
            }
        }
        checks=Set.copyOf(selected);references=Set.copyOf(refs);
    }
    private static boolean stable(StudioDataInput input){return switch(input.kind()){
        case CONSTANT -> true;
        case VARIABLE -> (input.source()==VariableDomain.WORLD||input.source()==VariableDomain.PLAYER)
                &&(input.role()==null||input.role()==StudioDataInput.Role.ACTOR);
        case ADD,SUBTRACT,MULTIPLY,DIVIDE,MIN,MAX -> input.inputs().stream().allMatch(CanvasConditionGates::stable);
        default -> false;
    };}
    public boolean active(){return !checks.isEmpty();}
    /** A plain interval after fully cached database prerequisites starts when they open.
     * Mixed events, action/function clocks and dynamic prefixes retain their own schedulers. */
    public long conditionalIntervalTicks(){
        var timer=program.schedule();
        if(!active()||program.sequence()!=null||program.combination()!=null||program.functionSource()!=null||program.delay()!=null
                ||program.event()!=com.reality.core.event.EventType.INTERVAL||program.timeWindow()!=null||timer==null
                ||!timer.timerMode().equals("interval")||!timer.timeUnit().equals("tick")||timer.delay()!=0||timer.repeat()!=0)return 0;
        for(int i=0;i<program.nodes().size();i++){
            var n=program.nodes().get(i);
            if(n.region()!=null||!n.tests().isEmpty()&&!checks.contains(i)||n.effect()!=null||n.script()!=null)return 0;
            if(n.trigger())return timer.interval();
        }
        return 0;
    }
    public Set<StudioDataInput> references(){return references;}
    public List<StudioDataInput> liveReferences(){
        var live=new LinkedHashSet<>(program.references());live.removeAll(references);
        for(int i=0;i<program.nodes().size();i++)if(!checks.contains(i)){
            var n=program.nodes().get(i);for(var t:n.tests()){live.addAll(t.left().references());live.addAll(t.right().references());}
            if(n.script()!=null)live.addAll(n.script().references());
            if(n.effect()!=null&&n.effect().mediaAction()!=null&&n.effect().mediaAction().screen()!=null&&n.effect().mediaAction().screen().input()!=null)live.addAll(n.effect().mediaAction().screen().input().references());
        }
        return List.copyOf(live);
    }
    public Snapshot sample(StudioDataInput.Context context){var values=new HashMap<Integer,Verdict>();for(int i:checks){var n=program.nodes().get(i);values.put(i,Verdict.of(CanvasItemProgram.test(n.tests(),n.all(),context)));}return new Snapshot(program,Map.copyOf(values));}
    public record Snapshot(CanvasEventProgram program,Map<Integer,Verdict> values,Set<Integer> subscribed){
        public Snapshot(CanvasEventProgram program,Map<Integer,Verdict> values){this(program,values,subscriptions(program,values));}
        public Snapshot{values=Map.copyOf(values);subscribed=Set.copyOf(subscribed);}
        /** Dynamic requirements may still reject an event. This only answers whether
         * the database gates have subscribed this path to the requested trigger. */
        public boolean open(int stop){return stop<0?!subscribed.isEmpty():subscribed.contains(stop);}
        private static Set<Integer> subscriptions(CanvasEventProgram program,Map<Integer,Verdict> values){
            var result=new HashSet<Integer>();var reached=new BitSet(program.nodes().size());reached.set(0);
            for(int i=0;i<program.nodes().size();i++)if(reached.get(i)){
                var n=program.nodes().get(i);if(n.effect()!=null||n.script()!=null)continue;
                var v=values.get(i);if(v==Verdict.UNKNOWN)continue;
                if(n.trigger())result.add(i);
                if(v==null&&n.tests().isEmpty()&&n.region()==null)v=n.all()?Verdict.PASS:Verdict.FAIL;
                for(var e:n.outputs())if(v==null||e.yes()==(v==Verdict.PASS))reached.set(e.target());
            }return result;
        }
        public Set<Integer> closedTriggers(){var result=new HashSet<Integer>();for(int i=0;i<program.nodes().size();i++)if(program.nodes().get(i).trigger()&&!open(i))result.add(i);return Set.copyOf(result);}
    }
}

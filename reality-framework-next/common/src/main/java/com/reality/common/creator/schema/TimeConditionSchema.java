package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasSequenceBudget;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.reality.core.event.EventType;

/** One compatibility boundary for the new independent input condition. Never normalizes
 * persisted content or hashes; older formats may contain only older accepted semantics. */
public final class TimeConditionSchema {
    private TimeConditionSchema(){}
    // Flow additions belong to the same unreleased protocol-60 content format.
    public static boolean functionTime(ItemBlueprint item){return item!=null&&(item.events().stream().anyMatch(p->p.functionSource()!=null||p.sequence()!=null||p.changeWatch()!=null&&(p.delay()!=null||p.combination()!=null)||p.potionInputs()&&(p.delay()!=null||p.combination()!=null&&p.combination().persistent()||p.schedule()!=null||p.id()!=null&&item.budgets().containsKey(p.id())))||item.placements().values().stream().anyMatch(TimeConditionSchema::functionTime));}
    public static boolean functionTime(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().functionSource()!=null||e.program().sequence()!=null||e.program().changeWatch()!=null&&(e.program().delay()!=null||e.program().combination()!=null));}
    public static boolean functionTime(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().functionSource()!=null||e.program().sequence()!=null||e.program().changeWatch()!=null&&(e.program().delay()!=null||e.program().combination()!=null));}
    public static boolean objectPeriodicAccumulation(ItemBlueprint item){return item!=null&&(item.placements().values().stream().anyMatch(TimeConditionSchema::objectPeriodicAccumulation)||item.events().stream().anyMatch(CanvasEventProgram::spatialCombination)||item.ground()!=null&&item.events().stream().anyMatch(p->p.combination()!=null&&item.ground().nodes().stream().anyMatch(n->n.id().equals(p.owner()))));}
    public static boolean objectPeriodicAccumulation(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().spatialCombination()||e.program().periodicCombination()&&e.program().combination().persistent());}
    public static boolean objectPeriodicAccumulation(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().spatialCombination()||e.program().periodicCombination()&&e.program().combination().persistent());}
    public static boolean objectPeriodicAny(ItemBlueprint item){return item!=null&&item.placements().values().stream().anyMatch(TimeConditionSchema::objectPeriodicAny);}
    public static boolean objectPeriodicAny(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().periodicCombination());}
    public static boolean objectPeriodicAny(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().periodicCombination());}
    public static boolean actionInterval(ItemBlueprint item){return item!=null&&(item.events().stream().anyMatch(p->p.actionInterval()!=null)||item.placements().values().stream().anyMatch(TimeConditionSchema::actionInterval));}
    public static boolean actionInterval(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().actionInterval()!=null);}
    public static boolean actionInterval(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().actionInterval()!=null);}
    public static boolean itemBudgetDelay(ItemBlueprint item){return item!=null&&item.events().stream().anyMatch(p->p.delay()!=null&&item.budgets().containsKey(p.id()));}
    public static boolean objectBudgetDelay(ItemBlueprint item){return item!=null&&item.placements().values().stream().anyMatch(TimeConditionSchema::objectBudgetDelay);}
    public static boolean objectBudgetDelay(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().delay()!=null&&(e.budget()!=null||budget(e.program())));}
    public static boolean objectBudgetDelay(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().delay()!=null&&(e.budget()!=null||budget(e.program())));}
    public static boolean budgetDisplay(ItemBlueprint item){return item!=null&&(item.budgets().values().stream().anyMatch(b->b.display()!=null)||item.placements().values().stream().anyMatch(TimeConditionSchema::budgetDisplay));}
    public static boolean budgetDisplay(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.budget()!=null&&e.budget().display()!=null);}
    public static boolean budgetDisplay(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.budget()!=null&&e.budget().display()!=null);}
    public static boolean budgetDisplaySource(JsonElement value){
        if(value==null||value.isJsonNull())return false;
        if(value.isJsonArray())return value.getAsJsonArray().asList().stream().anyMatch(TimeConditionSchema::budgetDisplaySource);
        if(!value.isJsonObject())return false;var object=value.getAsJsonObject();
        var mounts=object.get("mounts");if(mounts!=null&&mounts.isJsonObject()){
            var budget=mounts.getAsJsonObject().get("budget");if(budget!=null&&budget.isJsonObject()&&budget.getAsJsonObject().has("display"))return true;
        }
        return object.entrySet().stream().anyMatch(e->budgetDisplaySource(e.getValue()));
    }
    public static boolean groundDelay(ItemBlueprint item){return item.ground()!=null&&item.events().stream().anyMatch(p->p.delay()!=null&&item.ground().nodes().stream().anyMatch(n->n.id().equals(p.owner())));}
    public static boolean periodicDelay(ItemBlueprint item){return item.events().stream().anyMatch(CanvasEventProgram::singlePeriodicDelay)||item.placements().values().stream().anyMatch(TimeConditionSchema::periodicDelay);}
    public static boolean periodicDelay(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().singlePeriodicDelay());}
    public static boolean periodicDelay(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().singlePeriodicDelay());}
    public static boolean itemSustained(ItemBlueprint item){return item.events().stream().anyMatch(p->p.event()==EventType.CONDITION_SUSTAINED);}
    public static boolean budget(CanvasEventProgram p){return !CanvasSequenceBudget.of(p).isEmpty()||p.references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().timingValue());}
    public static boolean itemBudgetVisual(ItemBlueprint item){return java.util.Arrays.stream(ItemBlueprint.Form.values()).anyMatch(f->CanvasBudgetView.needed(CanvasBudgetView.canvas(item,f))||CanvasBudgetView.serverSelected(CanvasBudgetView.canvas(item,f)));}
    public static boolean budget(ItemBlueprint item){return !item.budgets().isEmpty()||itemBudgetVisual(item)||item.references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||item.events().stream().anyMatch(TimeConditionSchema::budget)||item.placements().values().stream().anyMatch(TimeConditionSchema::budget);}
    public static boolean budget(BlockBlueprint block){return block!=null&&(block.canvas().references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||block.events().stream().anyMatch(e->e.budget()!=null||budget(e.program())));}
    public static boolean budget(EntityBlueprint entity){return entity!=null&&(entity.canvas().references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||entity.events().stream().anyMatch(e->e.budget()!=null||budget(e.program())));}
    public static boolean budgetSource(JsonElement value){
        if(value==null||value.isJsonNull())return false;
        if(value.isJsonArray())return value.getAsJsonArray().asList().stream().anyMatch(TimeConditionSchema::budgetSource);
        if(!value.isJsonObject())return false;var o=value.getAsJsonObject();
        if(o.has("mounts")&&o.get("mounts").isJsonObject()&&o.getAsJsonObject("mounts").has("budget"))return true;
        if(o.has("ref")&&o.get("ref").isJsonPrimitive()&&o.get("ref").getAsString().startsWith("timer:"))return true;
        return o.entrySet().stream().anyMatch(e->budgetSource(e.getValue()));
    }
    public static boolean singlePeriodic(ItemBlueprint item){return item.events().stream().anyMatch(CanvasEventProgram::singlePeriodicWindow)||item.placements().values().stream().anyMatch(TimeConditionSchema::singlePeriodic);}
    public static boolean singlePeriodic(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().singlePeriodicWindow());}
    public static boolean singlePeriodic(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().singlePeriodicWindow());}
    public static boolean reactive(ItemBlueprint item){return item.events().stream().anyMatch(CanvasEventProgram::reactiveWindow)||item.placements().values().stream().anyMatch(TimeConditionSchema::reactive);}
    public static boolean reactive(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->e.program().reactiveWindow());}
    public static boolean reactive(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->e.program().reactiveWindow());}
    public static boolean expanded(CanvasEventProgram p){
        return p.timeWindow()!=null&&(p.periodicCombination()||p.delay()!=null)
                ||p.delay()!=null&&p.delay().window()!=null;
    }
    public static boolean expanded(ItemBlueprint item){return item.events().stream().anyMatch(TimeConditionSchema::expanded)||item.placements().values().stream().anyMatch(TimeConditionSchema::expanded);}
    public static boolean expanded(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->expanded(e.program()));}
    public static boolean expanded(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->expanded(e.program()));}
    public static boolean expanded(ExternalRule rule){
        var mounts=rule.mounts();
        return mounts!=null&&(mounts.window()!=null||mounts.timeWindow()!=null&&rule.combination()!=null&&rule.combination().events().contains(EventType.INTERVAL))
                ||expanded(rule.program());
    }
    /** A disabled authored window is still new source syntax and must not be hidden in an old record. */
    public static boolean independentSourceWindow(JsonObject document){return containsIndependentWindow(document);}
    private static boolean containsIndependentWindow(JsonElement value){
        if(value==null||value.isJsonNull())return false;
        if(value.isJsonObject()){
            var object=value.getAsJsonObject();var mounts=object.get("mounts");
            if(mounts!=null&&mounts.isJsonObject()&&mounts.getAsJsonObject().has("window"))return true;
            return object.entrySet().stream().anyMatch(e->containsIndependentWindow(e.getValue()));
        }
        return value.isJsonArray()&&value.getAsJsonArray().asList().stream().anyMatch(TimeConditionSchema::containsIndependentWindow);
    }
}

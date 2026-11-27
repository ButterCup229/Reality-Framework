package com.reality.neoforge.creator.content;
import com.google.gson.*;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.appearance.NativeBlockTexturePolicy;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.event.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import java.util.*;

/** Read-only definition checks against supplied variables and the native registry.
 * Callers own session/permission checks, commits and game-thread scheduling. */
public final class ContentDefinitionValidation {
    private ContentDefinitionValidation() {
    }
    public static void validateEntityVariables(EntityBlueprint entity,java.util.function.Function<VariableId,Optional<VariableDefinition>> definitions){
        for(var entry:entity.initialValues().entrySet()){
            var d=definitions.apply(VariableId.parse(entry.getKey())).orElseThrow(()->new IllegalArgumentException("生物初始绑定缺少定义："+entry.getKey()));
            if(d.domain()!=VariableDomain.ENTITY||Double.compare(d.set(entry.getValue()),entry.getValue())!=0)throw new IllegalArgumentException("生物初始值分区、范围或类型错误："+entry.getKey());
        }
        var refs=new ArrayList<>(entity.canvas().references());
        for(var event:entity.events()){
            var program=event.program();
            refs.addAll(program.references());
            if(program.changeWatch()!=null)refs.addAll(program.changeWatch().references());
            for(var node:program.nodes()){
                if(node.effect()!=null&&node.effect().databaseValue())refs.add(node.effect().timingValue()?StudioDataInput.timer(node.effect().subject(),node.effect().variable()):StudioDataInput.variable(node.effect().subject(),node.effect().variable()));
            }
        }
        for (var ref : refs) {
            if (ref.kind() == StudioDataInput.Kind.VARIABLE) {
                var d=definitions.apply(VariableId.parse(ref.key())).orElseThrow(()->new IllegalArgumentException("生物条件或效果引用的数值不存在："+ref.key()));
                if(d.domain()!=ref.source())throw new IllegalArgumentException("生物条件或效果数值分区不符："+ref.key());
            }
        }
    }
    public static void validateItem(ItemBlueprint item,java.util.function.Function<VariableId,Optional<VariableDefinition>> definitions) {
        item.validatePhysicalItem();
        validateAppearance(item.appearance());
        for (var canvas : java.util.stream.Stream.of(item.canvas(), item.ground()).filter(java.util.Objects::nonNull).toList()) {
            for (var n : canvas.nodes()) {
                if (n.object()) {
                    validateAppearance(n.appearance());
                    validateAppearance(n.handAppearance());
                    if (n.visualAsset() != null && VisualAssetReference.BLOCK_TEXTURE.equals(n.visualAsset().category())) {
                        var itemType = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(n.handAppearance()));
                        if (!(itemType instanceof net.minecraft.world.item.BlockItem blockItem)) {
                            throw new IllegalArgumentException("方块贴图载体需要原生方块物品外观");
                        }
                        validateTexturedBlock(blockItem.getBlock().defaultBlockState());
                    }
                }
            }
        }
        for(var block:item.placements().values()){
            for(var node:block.canvas().nodes())if(node.object()){
                var key=net.minecraft.resources.ResourceLocation.tryParse(node.appearance());
                var blocks=net.minecraft.core.registries.BuiltInRegistries.BLOCK;
                if(key==null||!blocks.containsKey(key)||blocks.get(key)==com.reality.neoforge.item.blueprint.BlueprintBlocks.BLOCK.get())throw new IllegalArgumentException("方块外观不存在或引用了载体自身");
                if(node.visualAsset()!=null&&!node.visualAsset().model())validateTexturedBlock(blocks.get(key).defaultBlockState());
            }
            for(var property:block.properties().values()){
                if(!java.util.Set.of("inherit","none").contains(property.drop()))validateAppearance(property.drop());
                if(property.container()!=null)for(var seed:property.container().contents()){
                    validateAppearance(seed.itemId());
                    var type=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(seed.itemId()));
                    if(seed.count()>new net.minecraft.world.SimpleContainer(0).getMaxStackSize(new net.minecraft.world.item.ItemStack(type)))throw new IllegalArgumentException("初始库存超过该物品单格堆叠上限："+seed.itemId());
                }
            }
            for(var entry:block.initialValues().entrySet()){
                var d=definitions.apply(VariableId.parse(entry.getKey())).orElseThrow();
                if(d.domain()!=VariableDomain.BLOCK||Double.compare(d.set(entry.getValue()),entry.getValue())!=0)throw new IllegalArgumentException("方块初始值分区或范围错误");
            }
            for(var ref:block.canvas().references())if(ref.kind()==com.reality.core.creator.graph.StudioDataInput.Kind.VARIABLE){
                var d=definitions.apply(VariableId.parse(ref.key())).orElseThrow();
                if(d.domain()!=ref.source())throw new IllegalArgumentException("方块条件来源分区错误");
            }
            for(var entry:block.events()){
                var event=entry.program();
                var refs=new ArrayList<>(event.references());
                if(event.changeWatch()!=null)refs.addAll(event.changeWatch().references());
                for(var node:event.nodes())if(node.effect()!=null){
                    var effect=node.effect();
                    if(effect.nativeStatus()!=null){
                        var nativeType=com.reality.neoforge.holder.NativeStatusEffects.validate(effect.nativeStatus());
                        if(event.event()==com.reality.core.event.EventType.CONDITION_SUSTAINED&&nativeType.value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能作为持续状态续期，请使用明确事件或间隔 tick");
                    }
                    else if(effect.databaseValue())refs.add(effect.timingValue()?StudioDataInput.timer(effect.subject(),effect.variable()):StudioDataInput.variable(effect.subject(),effect.variable()));
                }
                for(var ref:refs)if(ref.kind()==com.reality.core.creator.graph.StudioDataInput.Kind.VARIABLE){
                    var d=definitions.apply(VariableId.parse(ref.key())).orElseThrow();
                    if(d.domain()!=ref.source())throw new IllegalArgumentException("方块事件来源分区错误");
                }
            }
        }
        item.initialValues().forEach((key, value) -> {
            var d=definitions.apply(VariableId.parse(key)).orElseThrow(()->new IllegalArgumentException("初始数值不存在："+key));
            if(d.domain()!=VariableDomain.ITEM)throw new IllegalArgumentException("物品自身只能配置物品分区数值");
            if(Double.compare(d.set(value),value)!=0)throw new IllegalArgumentException("初始值超出该数值定义的范围或类型："+d.displayName());
        });
        for(var state:item.states()){
            if(state.appearance()!=null)validateAppearance(state.appearance());
        }
        var inputRefs=new ArrayList<com.reality.core.creator.graph.StudioDataInput>(item.references());
        if(item.ground()!=null)inputRefs.addAll(item.ground().references());
        for(var event:item.events()){
            if(event.changeWatch()!=null)inputRefs.addAll(event.changeWatch().references());
            inputRefs.addAll(event.references());
            for(var n:event.nodes())if(n.effect()!=null){
                // These variables are read later by display/interaction, not from the food event's target.
                // Validate their definitions without making eating require a target player.
                if(n.effect().displayAction()!=null&&n.effect().displayAction().display().kind().equals("value"))
                    validatePlayerOutputVariable(n.effect().displayAction().display().variable(),definitions);
                if(n.effect().displayAction()!=null)for(var ref:n.effect().displayAction().display().visibilityReferences())
                    validatePlayerOutputVariable(ref.key(),definitions);
                if(n.effect().behaviorAction()!=null)for(var ref:n.effect().behaviorAction().targets().references())
                    validatePlayerOutputVariable(ref.key(),definitions);
                if(n.effect().nativeStatus()!=null){
                    var type=com.reality.neoforge.holder.NativeStatusEffects.validate(n.effect().nativeStatus());
                    if(event.event()==EventType.CONDITION_SUSTAINED&&type.value().isInstantenous())throw new IllegalArgumentException("瞬时药水不能作为物品持续状态，请使用实际事件");
                }
                else if(n.effect().databaseValue())inputRefs.add(n.effect().timingValue()?StudioDataInput.timer(n.effect().subject(),n.effect().variable()):StudioDataInput.variable(n.effect().subject(),n.effect().variable()));
            }
        }
        for(var input:inputRefs){
            if(input.kind()==StudioDataInput.Kind.TIMER)continue;
            // exact binding/role validated by ItemBlueprint
            if(input.source()!=VariableDomain.PLAYER&&input.source()!=VariableDomain.WORLD&&input.source()!=VariableDomain.ITEM&&!(input.source()==VariableDomain.ENTITY&&input.role()==com.reality.core.creator.graph.StudioDataInput.Role.TARGET))throw new IllegalArgumentException("此物品状态没有该数据来源");
            if(input.kind()==com.reality.core.creator.graph.StudioDataInput.Kind.BUILTIN){
                if(com.reality.core.creator.player.PlayerIdentity.input(input)||com.reality.core.creator.trigger.CanvasTriggerQuota.input(input))continue;
                if(com.reality.core.creator.content.CanvasObjectStage.input(input))continue;
                if(com.reality.core.creator.trigger.CanvasInputKeys.REFERENCE.equals(input))continue;
                // Compiler-owned equipment gate; absent runtime slot always evaluates false.
                if(input.source()==VariableDomain.ITEM&&input.key().equals("equipment_active"))continue;
                if(com.reality.core.creator.graph.StudioPropertyCatalog.find(input.source(),input.key()).isEmpty())throw new IllegalArgumentException("原版属性尚未接入："+input.key());
            }
            else{
                var def=definitions.apply(VariableId.parse(input.key())).orElseThrow(()->new IllegalArgumentException("状态引用的数值不存在："+input.key()));
                if(def.domain()!=input.source()&&!(input.source()==VariableDomain.PLAYER&&def.domain()==VariableDomain.LEGACY))throw new IllegalArgumentException("状态数值来源与分区不符");
            }
        }
    }
    private static void validatePlayerOutputVariable(String key,java.util.function.Function<VariableId,Optional<VariableDefinition>> definitions){
        var definition=definitions.apply(VariableId.parse(key)).orElseThrow(()->new IllegalArgumentException("玩家效果引用的数值不存在："+key));
        if(definition.domain()!=VariableDomain.PLAYER&&definition.domain()!=VariableDomain.LEGACY)
            throw new IllegalArgumentException("玩家效果数值分区不符："+key);
    }
    private static void validateAppearance(String appearance) {
        var id=net.minecraft.resources.ResourceLocation.tryParse(appearance);
        var registry=net.minecraft.core.registries.BuiltInRegistries.ITEM;
        if(id==null||!registry.containsKey(id)||registry.get(id)==net.minecraft.world.item.Items.AIR||registry.get(id)==RealityMod.CRAFTED_ITEM.get())
            throw new IllegalArgumentException("外观需要选择已注册的非空物品，不能引用通用物品自身");
    }
    private static void validateTexturedBlock(net.minecraft.world.level.block.state.BlockState state){
        if((state.getRenderShape()!=net.minecraft.world.level.block.RenderShape.MODEL||state.hasBlockEntity())
            &&NativeBlockTexturePolicy.materialPrefix(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())==null)
            throw new IllegalArgumentException("此特殊方块贴图类别尚未接通；当前支持普通模型、箱子、末影箱、潜影盒、床、告示牌与钟，原发布配置保留");
    }
}

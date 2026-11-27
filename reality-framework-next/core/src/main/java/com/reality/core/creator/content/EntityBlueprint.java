package com.reality.core.creator.content;

import com.reality.core.creator.appearance.NativeEntityLayers;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetReferences;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.id.VariableId;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** A library definition, not a second entity. Native identity, motion and death remain shared. */
public record EntityBlueprint(UUID id,String name,String baseType,CanvasItemProgram canvas,
                              Map<UUID,Properties> properties,Map<String,Double> initialValues,List<CanvasEntityEvent> events,SharedBody sharedBody,EntitySharedAbilities sharedAbilities) {
    public EntityBlueprint(UUID id,String name,String baseType,CanvasItemProgram canvas,Map<UUID,Properties> properties,Map<String,Double> initialValues,List<CanvasEntityEvent> events,SharedBody sharedBody){this(id,name,baseType,canvas,properties,initialValues,events,sharedBody,null);}
    public EntityBlueprint(UUID id,String name,String baseType,CanvasItemProgram canvas,Map<UUID,Properties> properties,Map<String,Double> initialValues){this(id,name,baseType,canvas,properties,initialValues,List.of());}
    public EntityBlueprint(UUID id,String name,String baseType,CanvasItemProgram canvas,Map<UUID,Properties> properties,Map<String,Double> initialValues,List<CanvasEntityEvent> events){this(id,name,baseType,canvas,properties,initialValues,events,SharedBody.inherit());}
    /** One physical body for every observer. This budget is engine protection, not a variable limit. */
    public record SharedBody(String mode,double width,double height){
        public static final double MAX_PHYSICAL_EXTENT=64;
        public SharedBody{
            if(!Set.of("inherit","custom").contains(mode))throw new IllegalArgumentException("未知共享身体模式");
            if(!Double.isFinite(width)||!Double.isFinite(height)||width<=0||height<=0||(float)width<=0||(float)height<=0)throw new IllegalArgumentException("真实碰撞宽高需要正的有限数值");
            if(mode.equals("inherit")){width=.6;height=1.8;}
            else if(width>MAX_PHYSICAL_EXTENT||height>MAX_PHYSICAL_EXTENT)throw new IllegalArgumentException("真实碰撞体积超过当前安全预算（单轴 "+MAX_PHYSICAL_EXTENT+" 格），草稿保留，未发布、未截断");
        }
        public boolean custom(){return mode.equals("custom");}
        public static SharedBody inherit(){return new SharedBody("inherit",.6,1.8);}
    }
    public record Visual(String age,String biome,String profession,int professionLevel,double scale,Map<String,String> equipment,Map<String,VisualAssetReference> layers){
        public Visual(String age,String biome,String profession,int professionLevel,double scale,Map<String,String> equipment){this(age,biome,profession,professionLevel,scale,equipment,null);}
        public Visual{
            if(!Set.of("adult","baby").contains(age)||!Double.isFinite(scale)||scale<=0||professionLevel<1||professionLevel>5)throw new IllegalArgumentException("生物外观参数无效");
            TargetKey.parse(biome);TargetKey.parse(profession);equipment=Map.copyOf(equipment);
            if(!Set.of("head","chest","legs","feet","mainhand","offhand").containsAll(equipment.keySet()))throw new IllegalArgumentException("未知外观装备槽位");
            equipment.values().forEach(TargetKey::parse);
            layers=layers==null||layers.isEmpty()?null:Map.copyOf(layers);
            if(layers!=null&&(!NativeEntityLayers.KEYS.containsAll(layers.keySet())||layers.values().stream().anyMatch(r->!VisualAssetReference.ENTITY_TEXTURE.equals(r.category()))))throw new IllegalArgumentException("生物附加层贴图无效");
        }
        public Map<String,VisualAssetReference> layerTextures(){return layers==null?Map.of():layers;}
        public static Visual defaults(){return new Visual("adult","minecraft:plains","minecraft:none",1,1,Map.of());}
    }
    public record Properties(Visual visual,Double health,Double damage,boolean visible,boolean interactable,String drop,String attitude,Boolean passable,EntityNpcInteraction interaction){
        public Properties(Visual visual,Double health,Double damage,boolean visible,boolean interactable,String drop,String attitude,Boolean passable){this(visual,health,damage,visible,interactable,drop,attitude,passable,null);}
        public Properties(Visual visual,Double health,Double damage,boolean visible,boolean interactable,String drop,String attitude){this(visual,health,damage,visible,interactable,drop,attitude,null);}
        public Properties(Visual visual,Double health,Double damage,boolean visible,boolean interactable,String drop){this(visual,health,damage,visible,interactable,drop,null);}
        public Properties{
            Objects.requireNonNull(visual);Objects.requireNonNull(drop);
            if(attitude!=null&&!Set.of("default","hostile","ignore","friendly","neutral").contains(attitude))throw new IllegalArgumentException("未知对玩家态度");
            if("default".equals(attitude))attitude=null; // Preserve old stored hashes for inherited behaviour.
            if(Boolean.FALSE.equals(passable))passable=null; // Preserve legacy hashes for native collision.
            if(health!=null&&(!Double.isFinite(health)||health<=0)||damage!=null&&!Double.isFinite(damage))throw new IllegalArgumentException("生命需要正的有限数值，伤害需要有限数值");
            if(!Set.of("inherit","none").contains(drop))TargetKey.parse(drop);
        }
        public static Properties defaults(){return new Properties(Visual.defaults(),null,null,true,true,"inherit");}
        public boolean passThrough(){return Boolean.TRUE.equals(passable);}
    }
    public EntityBlueprint{
        Objects.requireNonNull(id);Objects.requireNonNull(name);TargetKey.parse(baseType);Objects.requireNonNull(canvas);
        sharedBody=sharedBody==null?SharedBody.inherit():sharedBody;
        if(sharedAbilities!=null&&sharedAbilities.empty())sharedAbilities=null;
        if(canvas.nodes().stream().anyMatch(n->n.visualAsset()!=null&&!n.visualAsset().kind("entity")))throw new IllegalArgumentException("生物对象只能使用生物贴图资产");
        if(name.isBlank()||name.length()>128)throw new IllegalArgumentException("生物内容名称需要 1–128 字符");
        properties=Map.copyOf(properties);initialValues=Map.copyOf(initialValues);events=events==null?List.of():List.copyOf(events);
        CanvasEventProgram.validateClocks(events.stream().map(CanvasEntityEvent::program).toList());
        var objects=new HashSet<UUID>();for(var node:canvas.nodes())if(node.object()){objects.add(node.id());TargetKey.parse(node.appearance());}
        if(!properties.keySet().equals(objects)||!canvas.nodes().getFirst().appearance().equals(baseType))throw new IllegalArgumentException("生物外观与功能卡归属不一致");
        for(var ref:canvas.references())if(!Set.of(VariableDomain.ENTITY,VariableDomain.PLAYER,VariableDomain.WORLD).contains(ref.source())||ref.role()==StudioDataInput.Role.TARGET)throw new IllegalArgumentException("生物外观不能借用未选择的命中目标或物品");
        initialValues.forEach((key,value)->{VariableId.parse(key);if(!Double.isFinite(value))throw new IllegalArgumentException("生物初始数值无效");});
        var eventIds=new HashSet<UUID>();if(events.size()>256)throw new IllegalArgumentException("生物事件超过安全容量");
        for(var event:events)if(!objects.contains(event.program().owner())||event.program().id()==null||!eventIds.add(event.program().id()))throw new IllegalArgumentException("生物事件归属或身份无效");
        for(var node:canvas.nodes())if(node.object())for(String layer:properties.get(node.id()).visual().layerTextures().keySet()){
            if(node.visualAsset()!=null&&node.visualAsset().model()||!NativeEntityLayers.supports(node.appearance(),layer))throw new IllegalArgumentException("此生物模型不支持附加层："+layer);
        }
        CanvasBudgetReferences.validate(VariableDomain.ENTITY,canvas,events.stream().map(CanvasEntityEvent::budget).filter(Objects::nonNull).toList(),events.stream().map(CanvasEntityEvent::program).toList());
    }
    public Properties properties(ItemBlueprint.Resolved resolved){return resolved.stateId()==null?new Properties(Visual.defaults(),null,null,true,false,"none"):properties.get(resolved.stateId());}
    public boolean hasAttitude(){return properties.values().stream().anyMatch(p->p.attitude()!=null);}
    public boolean hasSharedAbilities(){return sharedAbilities!=null;}
    public boolean hasPerPlayerCollision(){return properties.values().stream().anyMatch(Properties::passThrough);}
    public boolean hasHostileAttitude(){return properties.values().stream().anyMatch(p->"hostile".equals(p.attitude())||"neutral".equals(p.attitude()));}
    public Set<VisualAssetReference> visualAssets(){var assets=new HashSet<VisualAssetReference>();for(var n:canvas.nodes())if(n.visualAsset()!=null)assets.add(n.visualAsset());properties.values().forEach(p->assets.addAll(p.visual().layerTextures().values()));return Set.copyOf(assets);}
}

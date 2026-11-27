package com.reality.common.creator.authoring;
import com.google.gson.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Pure lowering of mounted appearance cards. Authoring identity/layout is never rewritten. */
final class ExternalAppearanceModules {
    private ExternalAppearanceModules(){}
    static JsonObject materialize(JsonObject state,String selectedId){
        var copy=state.deepCopy();
        apply(copy,selectedId);
        return copy;
    }
    /** Mutates only the private snapshot owned by the calling compiler. */
    static void apply(JsonObject copy,String selectedId){
        var boards=copy.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
        var selected=boards.asList().stream().map(JsonElement::getAsJsonObject).filter(b->selectedId.equals(text(b,"id",""))).findFirst().orElseThrow(()->new IllegalArgumentException("待发布画板不存在"));String ownerId=text(selected,"ownerId","");
        for(var raw:boards){var board=raw.getAsJsonObject();if(!selectedId.equals(text(board,"id",""))&&(ownerId.isEmpty()||!ownerId.equals(text(board,"ownerId",""))||!text(board,"form","").equals("ground")))continue;if(!board.has("nodes")||!board.has("edges")){if(!text(board,"inheritBoardId","").isEmpty())continue;throw new IllegalArgumentException("待发布流程缺少卡片或连线");}ExternalPeekCompiler.lowerEffects(board);var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");var map=new HashMap<String,JsonObject>();for(var value:nodes)map.put(text(value.getAsJsonObject(),"id",""),value.getAsJsonObject());var removed=new HashSet<String>();var seen=new HashSet<String>();
            for(var value:nodes){var n=value.getAsJsonObject();String ability=text(n,"ability","");if(!text(n,"type","").equals("function")||!Set.of("appearance","model","texture").contains(ability))continue;
                String id=text(n,"id",""),parent=text(n,"parentId","");var owner=map.get(parent);
                if(owner==null||!text(owner,"type","").equals("object")||!Set.of("item","block","entity").contains(text(owner,"kind","")))throw new IllegalArgumentException("外观卡必须唯一挂载到物品、方块或生物");
                var kinds=ability.equals("appearance")?List.of("model","texture"):List.of(ability);
                for(String kind:kinds)if(!seen.add(parent+":"+kind))throw new IllegalArgumentException("外观子卡不能与重复的旧模型／材质卡同时挂载");
                var incoming=edges.asList().stream().map(JsonElement::getAsJsonObject).filter(e->id.equals(text(e,"to",""))).toList();
                if(incoming.size()!=1||!flag(incoming.getFirst(),"mount",false)||!parent.equals(text(incoming.getFirst(),"from",""))||!text(incoming.getFirst(),"port","").equals("next")||edges.asList().stream().anyMatch(e->id.equals(text(e.getAsJsonObject(),"from",""))))throw new IllegalArgumentException("外观卡没有事件出口，必须实际挂载");
                var p=n.has("params")?n.getAsJsonObject("params"):new JsonObject();if(!(ability.equals("appearance")?Set.of("modelInventory","modelHeld","modelGround","textureInventory","textureHeld","textureGround","rotationX","rotationY","rotationZ","modelAnimation","animationRate"):Set.of("inventory","held","ground","rotationX","rotationY","rotationZ","modelAnimation","animationRate")).containsAll(p.keySet()))throw new IllegalArgumentException("未知外观子卡参数");
                if(!owner.has("props"))owner.add("props",new JsonObject());var props=owner.getAsJsonObject("props");boolean item=text(owner,"kind","").equals("item");for(String kind:kinds){String property=kind+"Asset";
                String inventory=ability.equals("appearance")?kind+"Inventory":"inventory";
                // Appearance cards take effect by being mounted, including older drafts
                // carrying the removed enabled switch. Model and texture stay independent.
                props.addProperty(property,text(p,inventory,""));
                for(String context:List.of("held","ground")){
                    String key=(context.equals("held")?"hand":"ground")+(kind.equals("model")?"ModelAsset":"TextureAsset");
                    String slot=ability.equals("appearance")?kind+(context.equals("held")?"Held":"Ground"):context;String chosen=text(p,slot,"$inherit");if(!item&&!chosen.equals("$inherit"))throw new IllegalArgumentException("只有物品有手持／背包／掉落物三种素材位置");
                    if(chosen.equals("$inherit"))props.remove(key);else props.addProperty(key,chosen);
                }
                }
                if(kinds.contains("model"))for(String field:List.of("rotationX","rotationY","rotationZ","modelAnimation","animationRate"))if(p.has(field))props.add(field,p.get(field).deepCopy());
                removed.add(id);
            }
            nodes.asList().removeIf(n->removed.contains(text(n.getAsJsonObject(),"id","")));edges.asList().removeIf(e->removed.contains(text(e.getAsJsonObject(),"to","")));
            for(var value:nodes){var n=value.getAsJsonObject();if(!text(n,"kind","").equals("item")||!n.has("props"))continue;var p=n.getAsJsonObject("props");for(String prefix:List.of("hand","ground"))if(p.has(prefix+"ModelAsset")||p.has(prefix+"TextureAsset")){if(!p.has(prefix+"ModelAsset"))p.addProperty(prefix+"ModelAsset",text(p,"modelAsset",""));if(!p.has(prefix+"TextureAsset"))p.addProperty(prefix+"TextureAsset",text(p,"textureAsset",""));}}
        }
    }
    static boolean modelProperty(String p){return com.reality.common.creator.assets.AssetSlots.modelProperty(p);}
    static String modelForTexture(String p){return com.reality.common.creator.assets.AssetSlots.modelForTexture(p);}
    static boolean textureProperty(String p){return com.reality.common.creator.assets.AssetSlots.textureProperty(p);}
    static boolean variant(String p){return com.reality.common.creator.assets.AssetSlots.variant(p);}
    static JsonObject contextProps(JsonObject original,String property){var p=original.deepCopy();String prefix=property.startsWith("hand")?"hand":property.startsWith("ground")?"ground":null;if(prefix!=null){p.addProperty("modelAsset",text(original,prefix+"ModelAsset",text(original,"modelAsset","")));p.addProperty("textureAsset",text(original,prefix+"TextureAsset",text(original,"textureAsset","")));}return p;}
}

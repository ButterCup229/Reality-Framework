package com.reality.neoforge.client.editor;


import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;

/** Authenticated local preview only. No packets, spawned entities, publication or chunk writes. */
public final class EditorObjectPreview {
    private static long lastUsed;
    public static String json(String body){try{return com.reality.common.creator.schema.CreatorJson.JSON.toJson(render(JsonParser.parseString(body).getAsJsonObject()));}catch(Exception|LinkageError e){RealityMod.LOGGER.debug("Native object preview unavailable",e);return com.reality.common.creator.schema.CreatorJson.JSON.toJson(new EditorSkinPreview.Result(false,false,"","无法预览："+Objects.toString(e.getMessage(),e.getClass().getSimpleName())));}}
    public static EditorSkinPreview.Result render(JsonObject q)throws Exception{
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return new EditorSkinPreview.Result(false,false,"","请先进入游戏世界");lastUsed=System.nanoTime();
        String kind=text(q,"kind",""),resource=text(q,"resource",""),context=text(q,"context","inventory");
        if(!Set.of("item","block","entity","player").contains(kind)||!Set.of("inventory","held","ground").contains(context))throw new IllegalArgumentException("未知预览类型");
        double yaw=number(q,"yaw",25,-360,360),pitch=number(q,"pitch",8,-80,80),zoom=number(q,"zoom",1,.2,3);
        var props=q.has("props")?q.getAsJsonObject("props"):new JsonObject();
        var assets=EditorPreviewAssets.get(kind,props,q.has("assets")?q.getAsJsonArray("assets"):new JsonArray());
        if(assets==null)return new EditorSkinPreview.Result(false,true,"","正在准备游戏预览素材…");
        if(kind.equals("player"))return EditorSkinPreview.custom(assets.skin(text(props,"skinModel","wide")),assets.key(),yaw,pitch,zoom,q.has("animated")&&q.get("animated").getAsBoolean());
        var id=ResourceLocation.parse(resource);String variant=text(q,"variant","");if(variant.length()>1024)throw new IllegalArgumentException("方块状态过长");
        var state=kind.equals("block")?BlockStateParser.parseForBlock(mc.level.holderLookup(net.minecraft.core.registries.Registries.BLOCK),resource+(variant.isBlank()?"":"["+variant+"]"),false).blockState():null;
        var stack=kind.equals("item")?(BuiltInRegistries.ITEM.containsKey(id)?new ItemStack(BuiltInRegistries.ITEM.get(id)):null):state==null?ItemStack.EMPTY:new ItemStack(state.getBlock());
        if(stack==null||kind.equals("item")&&stack.isEmpty())throw new IllegalArgumentException("游戏中未注册此物品："+resource);
        var entity=kind.equals("entity")?(BuiltInRegistries.ENTITY_TYPE.containsKey(id)?BuiltInRegistries.ENTITY_TYPE.get(id).create(mc.level):null):null;
        if(kind.equals("entity")&&entity==null)throw new IllegalArgumentException("游戏中未注册此生物："+resource);
        if(entity instanceof LivingEntity living&&!assets.hasModel())appearance(living,props);
        float scale=assets.hasModel()&&!kind.equals("entity")?1:(float)number(props,"visualScale",1,.001,1024);
        String png=EditorPreviewSurface.snapshot(gui->{
            if(entity instanceof LivingEntity living&&!assets.hasModel()){
                living.tickCount=q.has("animated")&&q.get("animated").getAsBoolean()?mc.player.tickCount:0;
                var rotation=new Quaternionf().rotateZ((float)Math.PI).rotateX((float)Math.toRadians(pitch)).rotateY((float)Math.toRadians(yaw));
                try(var scope=assets.entityScope(living)){net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(gui,200,160,(float)(220*zoom*scale/Math.max(1,living.getBbHeight())),new Vector3f(0,living.getBbHeight()/2,0),rotation,new Quaternionf(),living);}return;
            }
            PoseStack poses=gui.pose();poses.pushPose();try{
                poses.translate(200,160,0);float s=(float)(170*zoom*scale);poses.scale(s,-s,s);poses.mulPose(new Quaternionf().rotateX((float)Math.toRadians(pitch)).rotateY((float)Math.toRadians(yaw)));
                if(!assets.hasModel())poses.mulPose(new Quaternionf().rotationXYZ((float)Math.toRadians(number(props,"rotationX",0,-36000,36000)),(float)Math.toRadians(number(props,"rotationY",0,-36000,36000)),(float)Math.toRadians(number(props,"rotationZ",0,-36000,36000))));
                var display=switch(context){case "held"->ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;case "ground"->ItemDisplayContext.GROUND;default->ItemDisplayContext.GUI;};
                if(assets.draw(gui,state,stack,display))return;
                if(state!=null){poses.translate(-.5,-.5,-.5);mc.getBlockRenderer().renderSingleBlock(state,poses,gui.bufferSource(),15728880,OverlayTexture.NO_OVERLAY);}
                else if(entity!=null){poses.translate(0,-entity.getBbHeight()/2,0);var dispatcher=mc.getEntityRenderDispatcher();var camera=new Quaternionf(dispatcher.cameraOrientation());try(var scope=assets.entityScope(entity)){dispatcher.setRenderShadow(false);dispatcher.overrideCameraOrientation(new Quaternionf());dispatcher.render(entity,0,0,0,0,0,poses,gui.bufferSource(),15728880);}finally{dispatcher.setRenderShadow(true);dispatcher.overrideCameraOrientation(camera);}}
                else mc.getItemRenderer().renderStatic(stack,display,15728880,OverlayTexture.NO_OVERLAY,poses,gui.bufferSource(),mc.level,0);
            }finally{poses.popPose();}
        });
        return new EditorSkinPreview.Result(true,false,png,"MC 原生渲染 · "+resource+"；预览光照，不修改世界或玩家");
    }
    static String text(JsonObject q,String key,String fallback){return q.has(key)?q.get(key).getAsString():fallback;}
    private static void appearance(LivingEntity entity,JsonObject props){
        boolean baby=text(props,"entityAge","adult").equals("baby");
        if(entity instanceof net.minecraft.world.entity.AgeableMob mob)mob.setBaby(baby);
        if(entity instanceof net.minecraft.world.entity.monster.Zombie mob)mob.setBaby(baby);
        if(entity instanceof net.minecraft.world.entity.monster.piglin.Piglin mob)mob.setBaby(baby);
        if(entity instanceof net.minecraft.world.entity.monster.Zoglin mob)mob.setBaby(baby);
        if(entity instanceof net.minecraft.world.entity.npc.VillagerDataHolder villager){
            var biome=ResourceLocation.parse(text(props,"entityBiome","plains"));var profession=ResourceLocation.parse(text(props,"entityProfession","none"));
            if(!BuiltInRegistries.VILLAGER_TYPE.containsKey(biome)||!BuiltInRegistries.VILLAGER_PROFESSION.containsKey(profession))throw new IllegalArgumentException("未知村民服装或职业");
            int rank=switch(text(props,"entityProfessionLevel","stone")){case "stone"->1;case "iron"->2;case "gold"->3;case "emerald"->4;case "diamond"->5;default->throw new IllegalArgumentException("职业等级无效");};
            villager.setVillagerData(new net.minecraft.world.entity.npc.VillagerData(BuiltInRegistries.VILLAGER_TYPE.get(biome),BuiltInRegistries.VILLAGER_PROFESSION.get(profession),rank));
        }
        for(String slot:List.of("head","chest","legs","feet","mainhand","offhand")){
            String value=text(props,"entityGear_"+slot,"none");if(value.equals("none"))continue;
            if(Set.of("head","chest","legs","feet").contains(slot)&&Set.of("leather","chainmail","iron","gold","diamond","netherite").contains(value))value="minecraft:"+(value.equals("gold")?"golden":value)+"_"+switch(slot){case "head"->"helmet";case "chest"->"chestplate";case "legs"->"leggings";default->"boots";};
            var id=ResourceLocation.parse(value);if(!BuiltInRegistries.ITEM.containsKey(id))throw new IllegalArgumentException("未知装备物品："+value);
            entity.setItemSlot(net.minecraft.world.entity.EquipmentSlot.byName(slot),new ItemStack(BuiltInRegistries.ITEM.get(id)));
        }
    }
    static double number(JsonObject q,String key,double fallback,double min,double max){double v=q.has(key)?q.get(key).getAsDouble():fallback;if(!Double.isFinite(v)||v<min||v>max)throw new IllegalArgumentException("预览参数超出范围："+key);return v;}
    public static void idle(){if(lastUsed!=0&&System.nanoTime()-lastUsed>30_000_000_000L)clear();}
    public static void clear(){lastUsed=0;EditorPreviewAssets.clear();EditorPreviewSurface.clear();}
    private EditorObjectPreview(){}
}

package com.reality.neoforge.client.editor;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.reality.common.creator.editor.EditorSkinPreviewRequest;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.compat.ysm.YsmModelCatalog;
import com.reality.neoforge.compat.ysm.YsmPlayerVisuals;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;
import java.nio.file.Files;
import java.util.*;

/** Read-only local rendering in the isolated CompatQA world. Excluded from release. */
public final class EditorSkinPreviewClientSmoke {
    private static int stage,ticks,objectStage;
    private static String generatedItem,skinRevision,nativeChest;
    private static String front,ysmFirst;
    private static final List<String> ysmIds=new ArrayList<>();
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void tick(Minecraft mc)throws Exception{
        if(++ticks<60||ticks%4!=0)return;
        check(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-compat-smoke"),"isolated directory");
        if(ticks>1200)throw new AssertionError("skin preview timed out at "+stage);
        int entities=count(mc);float yaw=mc.player.getYRot(),pitch=mc.player.getXRot();
        if(stage<2){
            var result=EditorSkinPreview.render(new EditorSkinPreviewRequest("original","","","default",stage==0?25:115,8,1));if(result.pending())return;
            check(result.ready(),result.message());capture(mc,result,"skin-preview-"+stage+".png");
            if(stage==0){front=result.image();skinRevision=result.revision();}else check(!front.equals(result.image()),"rotation changes native pixels");stage++;
        }else if(stage==2&&ModList.get().isLoaded("yes_steve_model")){
            var catalog=JsonParser.parseString(YsmModelCatalog.json()).getAsJsonObject();check(catalog.get("supported").getAsBoolean(),catalog.toString());
            for(var id:catalog.getAsJsonArray("models"))ysmIds.add(id.getAsString());if(ysmIds.isEmpty())return;
            if(ysmIds.contains("dr_daryl_theyhh")){ysmIds.remove("dr_daryl_theyhh");ysmIds.addFirst("dr_daryl_theyhh");}
            stage++;
        }else if(stage==3){
            var name=ysmIds.getFirst();long reads=YsmPlayerVisuals.renderReads();
            var result=EditorSkinPreview.render(new EditorSkinPreviewRequest("ysm","",name,"default",25,8,1));if(result.pending())return;
            check(result.ready(),result.message());check(YsmPlayerVisuals.renderReads()>reads,"official YSM renderer intercepted for preview");
            capture(mc,result,"ysm-preview.png");ysmFirst=result.image();check(!ysmFirst.equals(front),"YSM differs from vanilla skin");stage++;
        }else{
            if(!objects(mc))return;
            check(count(mc)==entities&&mc.player.getYRot()==yaw&&mc.player.getXRot()==pitch,"preview did not mutate live entities");
            EditorSkinPreview.clear();EditorObjectPreview.clear();RealityMod.LOGGER.info("EDITOR_SKIN_PREVIEW_PASS native skin pixels; rotation; unspawned mannequin; bounded cleanup; YSM={}",ysmFirst!=null);mc.stop();return;
        }
        check(count(mc)==entities&&mc.player.getYRot()==yaw&&mc.player.getXRot()==pitch,"preview did not mutate live entities");
    }
    private static boolean objects(Minecraft mc)throws Exception{
        if(objectStage==0){var r=EditorSkinPreview.render(new EditorSkinPreviewRequest("original","","","default",25,8,1,false,skinRevision));if(r.pending())return false;check(r.ready()&&r.image().isEmpty(),"unchanged skin revision skips PNG");objectStage++;return false;}
        String[] kinds={"item","block","block","entity","item","item","block","player","block","item","entity","entity"};
        String[] ids={"minecraft:diamond_sword","minecraft:oak_slab","minecraft:chest","minecraft:cow","minecraft:paper","minecraft:paper","minecraft:stone","","minecraft:chest","minecraft:stone","minecraft:zombie","minecraft:villager"};
        int at=objectStage-1;if(at>=kinds.length){if(!personalPreview(mc))return false;RealityMod.LOGGER.info("EDITOR_OBJECT_PREVIEW_PASS native item, blockstate, chest renderer, entity, custom item texture, display context, block texture, custom skin, custom chest texture, imported glTF mesh, baby and gear, villager profession; unchanged skin skips rendering");return true;}
        var q=new com.google.gson.JsonObject();q.addProperty("kind",kinds[at]);q.addProperty("resource",ids[at]);q.addProperty("context",at==5?"ground":"inventory");if(at==1)q.addProperty("variant","type=top");
        if(at>=4&&at<=8){var p=new com.google.gson.JsonObject();p.addProperty("textureAsset","fixture");q.add("props",p);
            byte[] bytes;try(var input=mc.getResourceManager().getResource(net.minecraft.resources.ResourceLocation.withDefaultNamespace(at==7?"textures/entity/player/wide/steve.png":"textures/item/apple.png")).orElseThrow().open()){bytes=input.readAllBytes();}
            var asset=new com.google.gson.JsonObject();asset.addProperty("id","fixture");asset.addProperty("name","fixture.png");asset.addProperty("kind","texture");asset.addProperty("data","data:image/png;base64,"+Base64.getEncoder().encodeToString(bytes));var list=new com.google.gson.JsonArray();list.add(asset);q.add("assets",list);
        }
        if(at==9){
            var data=java.nio.ByteBuffer.allocate(36).order(java.nio.ByteOrder.LITTLE_ENDIAN);for(float v:new float[]{0,0,0,1,0,0,0,1,0})data.putFloat(v);
            String gltf="{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0}}]}],\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"}],\"bufferViews\":[{\"buffer\":0,\"byteLength\":36}],\"buffers\":[{\"byteLength\":36,\"uri\":\"data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(data.array())+"\"}]}";
            var p=new com.google.gson.JsonObject();p.addProperty("modelAsset","mesh");q.add("props",p);var a=new com.google.gson.JsonObject();a.addProperty("id","mesh");a.addProperty("name","triangle.gltf");a.addProperty("kind","model");a.addProperty("data","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(gltf.getBytes(java.nio.charset.StandardCharsets.UTF_8)));var list=new com.google.gson.JsonArray();list.add(a);q.add("assets",list);
        }
        if(at>=10){var p=new com.google.gson.JsonObject();if(at==10){p.addProperty("entityAge","baby");p.addProperty("entityGear_head","gold");p.addProperty("entityGear_mainhand","minecraft:diamond_sword");}else{p.addProperty("entityBiome","desert");p.addProperty("entityProfession","librarian");p.addProperty("entityProfessionLevel","diamond");}q.add("props",p);}
        int entities=count(mc),draw=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);boolean depth=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        var result=EditorObjectPreview.render(q);if(result.pending())return false;check(result.ready(),result.message());capture(mc,result,"object-preview-"+at+".png");
        if(at==2)nativeChest=result.image();if(at==4)generatedItem=result.image();if(at==5)check(!generatedItem.equals(result.image()),"generated item ground transform differs from inventory");if(at==8)check(!nativeChest.equals(result.image()),"special chest renderer uses preview-only texture");
        check(count(mc)==entities,"no preview entity spawned");check(draw==org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING)&&depth==org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST),"GL framebuffer and depth restored");objectStage++;return false;
    }
    private static int count(Minecraft mc){int count=0;for(var e:mc.level.entitiesForRendering())count++;return count;}
    private static int personalStage;private static String personalRevision;private static Object personalState;private static java.lang.reflect.Method personalSelect;private static com.reality.core.creator.appearance.YsmSkin personalBefore;
    private static boolean personalPreview(Minecraft mc)throws Exception{
        if(!ModList.get().isLoaded("yes_steve_model"))return true;
        if(personalStage==0){
            boolean legacy=ModList.get().getModContainerById("yes_steve_model").orElseThrow().getModInfo().getVersion().toString().equals("2.4.1");
            var type=Class.forName("com.elfmcys.yesstevemodel."+(legacy?"OO0O0oOoOoOOo0O0O000OOoo":"OoooO0OO0000O00oo0Oo00OO"));
            personalState=((Optional<?>)type.getMethod(legacy?"oOO0OOoOOOO0OoooOO0oO000":"oOoo00O0o0oO0o0oO00OO0O0",legacy?net.minecraft.client.player.AbstractClientPlayer.class:net.minecraft.world.entity.player.Player.class).invoke(null,mc.player)).orElseThrow();
            personalSelect=type.getMethod(legacy?"oOO0OOoOOOO0OoooOO0oO000":"oOo0OO0O0o000OO0O000oo0o",String.class,String.class);
            personalBefore=com.reality.neoforge.compat.ysm.YsmPreviewScope.personal(mc.player);personalSelect.invoke(personalState,ysmIds.getFirst(),"default");personalStage++;return false;
        }
        String expected=personalStage==1?ysmIds.getFirst():ysmIds.getLast();var before=com.reality.neoforge.compat.ysm.YsmPreviewScope.personal(mc.player);if(before==null||!before.model().equals(expected))return false;
        var r=EditorSkinPreview.render(new EditorSkinPreviewRequest("original","","","default",25,8,1,false,personalRevision==null?skinRevision:personalRevision));if(r.pending())return false;
        check(r.ready()&&!r.image().isEmpty(),"changed personal YSM refreshes original preview");check(before.equals(com.reality.neoforge.compat.ysm.YsmPreviewScope.personal(mc.player)),"preview never changes personal YSM selection");
        capture(mc,r,"personal-ysm-"+personalStage+".png");
        if(personalStage==1&&ysmIds.size()>1){personalRevision=r.revision();personalSelect.invoke(personalState,ysmIds.getLast(),"default");personalStage++;return false;}
        if(personalBefore!=null)personalSelect.invoke(personalState,personalBefore.model(),personalBefore.texture());
        RealityMod.LOGGER.info("EDITOR_PERSONAL_YSM_PREVIEW_PASS own model baseline, selected identifiers, changed model invalidates revision, independent render state");return true;
    }
    private static void capture(Minecraft mc,EditorSkinPreview.Result result,String filename)throws Exception{
        byte[] png=Base64.getDecoder().decode(result.image().substring("data:image/png;base64,".length()));
        try(var image=NativeImage.read(new java.io.ByteArrayInputStream(png))){
            check(image.getWidth()==400&&image.getHeight()==320,"bounded native PNG");int colored=0;
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)if((image.getPixelRGBA(x,y)>>>24)>0)colored++;
            check(colored>500&&colored<image.getWidth()*image.getHeight(),"real model pixels on transparent background: "+colored);
            var folder=mc.gameDirectory.toPath().resolve("screenshots");Files.createDirectories(folder);image.writeToFile(folder.resolve(filename));
        }
    }
    private EditorSkinPreviewClientSmoke(){}
}

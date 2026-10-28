package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.render.item.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import java.util.*;

/** Isolated real render comparison. Does not open a chest or repeat container transactions. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ExternalItemVisualSmoke {
    private static final List<String> TARGETS=List.of("apple","grass_block","oak_leaves","potion","chest","shield","trident","spyglass","diamond_chestplate");
    private static volatile boolean setup,ready,visualPassed,passed,networkStarted,pickupRequested;private static volatile Throwable failure;private static List<UUID> ids=List.of();private static int frame;
    private static volatile UUID networkBlueprint;private static volatile int groundEntity=-1;private static volatile String physicalIdentity;
    private static boolean networkPassed,shieldStarted,shieldUseRequested;
    public static void tick(int ticks){
        var mc=Minecraft.getInstance();if(failure!=null)throw new AssertionError("Item visual QA failed",failure);
        if(ticks>500&&!passed)throw new AssertionError("Item visual QA timed out: shieldStarted="+shieldStarted+", requested="+shieldUseRequested+", using="+mc.player.isUsingItem()+", blocking="+mc.player.isBlocking());
        if(!setup){setup=true;mc.getSingleplayerServer().execute(()->{try{
            var server=mc.getSingleplayerServer();var player=server.getPlayerList().getPlayerByName("CanvasQA");var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
            CreatorWorkbenchService.start(server,data.resolve("item-visual-"+UUID.randomUUID()));var all=new ArrayList<UUID>();
            for(String target:TARGETS){var doc=document(target);ExternalContentDelivery.give(player,doc,"visual-"+target);all.add(BlueprintItem.id(player.getMainHandItem()).orElseThrow());}
            ids=List.copyOf(all);ready=true;
        }catch(Throwable error){failure=error;}});}
        if(visualPassed&&!networkStarted){networkStarted=true;mc.getSingleplayerServer().execute(()->{try{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");ExternalContentDelivery.give(player,networkDocument(),"network-held");var stack=player.getMainHandItem();networkBlueprint=BlueprintItem.id(stack).orElseThrow();physicalIdentity=BlueprintStacks.eventIdentity(stack);
            if(!player.drop(true))throw new AssertionError("network QA toss failed");var entity=player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,player.getBoundingBox().inflate(8)).stream().filter(e->BlueprintItem.id(e.getItem()).filter(networkBlueprint::equals).isPresent()).findFirst().orElseThrow();
            entity.setNoGravity(true);entity.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);entity.setPickUpDelay(1000);groundEntity=entity.getId();
        }catch(Throwable error){failure=error;}});}
        if(groundEntity>=0&&!pickupRequested&&mc.level.getEntity(groundEntity) instanceof net.minecraft.world.entity.item.ItemEntity ground){
            var stack=ground.getItem();double charge=new BlueprintContext(stack,mc.level,mc.player).variable(com.reality.core.variable.VariableDomain.ITEM,com.reality.core.id.VariableId.parse("itemvisual:charge")).orElse(-1);
            if(charge>=3){if(!BlueprintVisualProjection.project(stack,ItemDisplayContext.GROUND).is(Items.DIAMOND))throw new AssertionError("synced ground values did not update appearance");if(!physicalIdentity.equals(BlueprintStacks.eventIdentity(stack)))throw new AssertionError("ground packet changed identity");
                pickupRequested=true;mc.getSingleplayerServer().execute(()->{try{var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");var entity=(net.minecraft.world.entity.item.ItemEntity)player.level().getEntity(groundEntity);entity.setNoPickUpDelay();entity.playerTouch(player);}catch(Throwable error){failure=error;}});
            }
        }
        if(pickupRequested&&mc.level.getEntity(groundEntity)==null){var stack=mc.player.getInventory().items.stream().filter(s->BlueprintItem.id(s).filter(networkBlueprint::equals).isPresent()).findFirst().orElse(null);
            if(stack!=null){if(!physicalIdentity.equals(BlueprintStacks.eventIdentity(stack))||!BlueprintVisualProjection.project(stack,ItemDisplayContext.GUI).is(Items.STICK))throw new AssertionError("pickup did not preserve identity / restore held form");
                // Removal and inventory packets need not arrive in the same client tick.
                if(new BlueprintContext(stack,mc.level,mc.player).variable(com.reality.core.variable.VariableDomain.ITEM,com.reality.core.id.VariableId.parse("itemvisual:charge")).orElse(-1)!=3)return;
                if(!networkPassed)RealityMod.LOGGER.info("EXTERNAL_GROUND_NETWORK_PASS actual entity packets update ground appearance; pickup restores held form and preserves identity/value");networkPassed=true;
            }
        }
        if(networkPassed&&!shieldStarted){shieldStarted=true;mc.getSingleplayerServer().execute(()->{try{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");
            for(var slot:List.of(net.minecraft.world.entity.EquipmentSlot.OFFHAND,net.minecraft.world.entity.EquipmentSlot.CHEST)){
                var id=ids.get(slot==net.minecraft.world.entity.EquipmentSlot.OFFHAND?5:8);
                for(int i=0;i<player.getInventory().items.size();i++){var stack=player.getInventory().items.get(i);if(BlueprintItem.id(stack).filter(id::equals).isPresent()){player.getInventory().setItem(i,ItemStack.EMPTY);player.setItemSlot(slot,stack);break;}}
            }
        }catch(Throwable error){failure=error;}});}
        if(shieldStarted&&!shieldUseRequested&&BlueprintItem.id(mc.player.getOffhandItem()).filter(ids.get(5)::equals).isPresent()){
            shieldUseRequested=true;mc.options.keyUse.setDown(true);mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.OFF_HAND);
        }
        if(shieldStarted&&!passed&&mc.player.isBlocking()&&BlueprintItem.id(mc.player.getOffhandItem()).filter(ids.get(5)::equals).isPresent()&&BlueprintItem.id(mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST)).filter(ids.get(8)::equals).isPresent()){
            var source=mc.player.getOffhandItem();var vanilla=new ItemStack(Items.SHIELD);var renderer=mc.getItemRenderer();var expected=BlueprintVisualProjection.modelProperties(source,vanilla,()->renderer.getModel(vanilla,mc.level,mc.player,0));
            var actual=renderer.getModel(source,mc.level,mc.player,0);var inactive=renderer.getModel(vanilla,mc.level,mc.player,0);
            if(actual!=expected||actual==inactive||mc.player.getUseItem()!=source)throw new AssertionError("native shield blocking property or scoped identity restoration");
            long armorBefore=BlueprintVisualProjection.armorRenders();var pose=new com.mojang.blaze3d.vertex.PoseStack();var buffers=mc.renderBuffers().bufferSource();
            mc.getEntityRenderDispatcher().getRenderer(mc.player).render(mc.player,0,0,pose,buffers,15728880);buffers.endBatch();
            if(BlueprintVisualProjection.armorRenders()<=armorBefore)throw new AssertionError("native armor layer did not render blueprint target");
            passed=true;mc.options.keyUse.setDown(false);mc.gameMode.releaseUsingItem(mc.player);RealityMod.LOGGER.info("EXTERNAL_EQUIPMENT_CLIENT_PASS real client offhand use, native shield blocking model, restored physical use identity and native armor layer");
        }
        if(passed&&ticks>100)mc.stop();
    }
    private static JsonObject document(String target){
        var doc=JsonParser.parseString("""
        {"privateContent":{"studio":{"canvas":{"boards":[
        {"id":"visual-%s","ownerId":"owner-%s","name":"原生物品绘制测试 %s","form":"held","values":{},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:%s","handSkin":"minecraft:chest"}}],"edges":[]},
        {"id":"ground-%s","ownerId":"owner-%s","name":"地上玻璃","form":"ground","values":{},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:glass"}}],"edges":[]}
        ]}}}}
        """.formatted(target,target,target,target,target,target)).getAsJsonObject();
        if(target.equals("shield")||target.equals("diamond_chestplate")){
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("handSkin","minecraft:"+target);
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"equipment\",\"type\":\"function\",\"ability\":\"equipment\",\"parentId\":\"root\",\"params\":{\"slot\":\""+(target.equals("shield")?"offhand":"chest")+"\",\"blocking\":true}}"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"equipment\",\"port\":\"next\",\"mount\":true}"));
        }
        return doc;
    }
    private static JsonObject networkDocument(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"itemvisual:charge","domain":"item","initial":0}],"canvas":{"boards":[
        {"id":"network-held","ownerId":"network-one","name":"地面网络测试","form":"held","values":{"itemvisual:charge":0},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}}],"edges":[]},
        {"id":"network-ground","ownerId":"network-one","name":"地面","form":"ground","values":{},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:glass"}},
        {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"self","ref":"itemvisual:charge","op":">=","right":"number","value":3}]},
        {"id":"diamond","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},
        {"id":"tick","type":"trigger","event":"tick","ticks":2},{"id":"out","type":"effect","effect":"add","target":"self","ref":"itemvisual:charge","value":1}],
        "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"diamond","port":"yes"},{"from":"root","to":"tick","port":"next"},{"from":"tick","to":"out","port":"next"}]}
        ]}}}}
        """).getAsJsonObject();}
    @SubscribeEvent public static void draw(RenderGuiEvent.Post event){
        if(!Boolean.getBoolean("reality.externalItemVisualSmoke")||!ready||visualPassed)return;var mc=Minecraft.getInstance();if(mc.player==null||mc.screen!=null)return;
        try{
            var stacks=new ArrayList<ItemStack>();for(var id:ids){var stack=mc.player.getInventory().items.stream().filter(s->BlueprintItem.id(s).filter(id::equals).isPresent()).findFirst().orElse(null);if(stack==null||BlueprintItem.definition(stack,mc.level).isEmpty())return;stacks.add(stack);}
            int left=mc.getWindow().getGuiScaledWidth()-90,right=left+40,gap=Math.min(26,(mc.getWindow().getGuiScaledHeight()-40)/TARGETS.size());if(gap<16)throw new AssertionError("QA viewport too short for icon samples");
            var g=event.getGuiGraphics();g.fill(left-10,10,right+30,20+TARGETS.size()*gap,0xff202020);
            for(int i=0;i<TARGETS.size();i++){var vanilla=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(TARGETS.get(i))));g.renderItem(vanilla,left,20+i*gap);g.renderItem(stacks.get(i),right,20+i*gap);}
            g.flush();if(++frame<10)return;
            int scale=(int)mc.getWindow().getGuiScale();if(scale<1||scale!=mc.getWindow().getGuiScale())throw new AssertionError("QA requires integer GUI scale");
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                var screenshot=mc.gameDirectory.toPath().resolve("screenshots/native-item-target-"+System.currentTimeMillis()+".png");image.writeToFile(screenshot);RealityMod.LOGGER.info("EXTERNAL_ITEM_QA_SCREEN {} scale={}",screenshot,scale);
                for(int i=0;i<TARGETS.size();i++){int changed=0,pixels=0;for(int y=0;y<16*scale;y++)for(int x=0;x<16*scale;x++){
                    int a=image.getPixelRGBA(left*scale+x,(20+i*gap)*scale+y),b=image.getPixelRGBA(right*scale+x,(20+i*gap)*scale+y);
                    if(a!=b)changed++;if((a&0xffffff)!=0x202020)pixels++;
                }if(changed!=0||pixels<10)throw new AssertionError(TARGETS.get(i)+" native icon differs: changed="+changed+", visible="+pixels);
                RealityMod.LOGGER.info("EXTERNAL_ITEM_PIXEL_PASS {} exact native icon",TARGETS.get(i));}
            }
            var source=stacks.getFirst();var before=source.copy();var held=BlueprintVisualProjection.project(source,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND);var ground=BlueprintVisualProjection.project(source,ItemDisplayContext.GROUND);
            if(!held.is(Items.CHEST)||!ground.is(Items.GLASS)||BlueprintItem.id(ground).isPresent())throw new AssertionError("form projection or identity isolation");
            long created=BlueprintVisualProjection.projections();for(int i=0;i<10000;i++)if(BlueprintVisualProjection.project(source,ItemDisplayContext.GROUND)!=ground)throw new AssertionError("unstable ground proxy cache");
            if(BlueprintVisualProjection.projections()!=created||!ItemStack.matches(before,source))throw new AssertionError("render allocated repeatedly or mutated gameplay source");
            if(BlueprintVisualProjection.renders()==0||BlueprintVisualProjection.customRenders()==0)throw new AssertionError("native renderer hooks not used");
            // Explicitly invoke the real ItemEntityRenderer; its model query must see GROUND.
            var entity=new net.minecraft.world.entity.item.ItemEntity(mc.level,mc.player.getX(),mc.player.getY(),mc.player.getZ(),source.copy());
            var pose=new com.mojang.blaze3d.vertex.PoseStack();var buffers=mc.renderBuffers().bufferSource();
            mc.getEntityRenderDispatcher().getRenderer(entity).render(entity,0,0,pose,buffers,15728880);buffers.endBatch();
            if(BlueprintVisualProjection.context()!=ItemDisplayContext.GUI)throw new AssertionError("ground render leaked scoped context");
            visualPassed=true;RealityMod.LOGGER.info("EXTERNAL_ITEM_NATIVE_VISUAL_PASS {} exact native icons, hand chest, ground glass, custom renderer, 10000 cached reads and unchanged physical item",TARGETS.size());
        }catch(Throwable error){failure=error;}
    }
}

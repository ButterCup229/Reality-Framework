package com.reality.neoforge.creator.content;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Items;
import java.util.*;

/** Explicit QA client packets and rendered-model assertions; excluded from release. */
final class ExternalEntityEditorSmoke {
    private static int stage;
    private static UUID entity;
    private static long firstClickTick;
    static void tick(Minecraft mc){
        if(mc.player==null||mc.level==null||mc.gameMode==null)return;
        var san=com.reality.core.id.VariableId.parse("entitybrowser:san");
        if(stage==0){
            if(!mc.player.getMainHandItem().is(Items.PIG_SPAWN_EGG)||com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)!=50)return;
            stage=1;var floor=new BlockPos(500,63,494);mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,new net.minecraft.world.phys.BlockHitResult(floor.getCenter(),net.minecraft.core.Direction.UP,floor,false));
        }
        for(var candidate:mc.level.entitiesForRendering())if(candidate instanceof LivingEntity real){
            var view=ClientEntityProjectionCache.get(real);if(view==null||!view.name().startsWith("生物流程浏览器测试")||entity!=null&&!entity.equals(real.getUUID()))continue;
            if(stage==1&&view.disguise().equals("minecraft:pig")&&view.maxHealth()==100){entity=real.getUUID();stage=2;RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_BASE_READY actual spawn packet and root projection");}
            if(stage==2&&view.disguise().equals("minecraft:villager")&&view.maxHealth()==200){
                var dummy=dummy(real);if(!(dummy instanceof Villager villager)||villager.isBaby()||villager.getVillagerData().getLevel()!=5)continue;
                check(villager.getVillagerData().getProfession()==net.minecraft.world.entity.npc.VillagerProfession.LIBRARIAN,"actual native librarian renderer data");
                check(real.getType()==EntityType.PIG&&view.visual().scale()==1.5,"appearance did not replace real body");stage=3;shot(mc,"entity-adult");RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_ADULT_READY server-selected form, real villager dummy, profession, equipment payload and scale");
            }
            if(stage==3&&view.visual()!=null&&view.visual().age().equals("baby")){
                var dummy=dummy(real);if(!(dummy instanceof Villager villager)||!villager.isBaby())continue;
                check(real instanceof AgeableMob ageable&&!ageable.isBaby(),"child appearance leaves real body adult");stage=4;shot(mc,"entity-baby");RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_BABY_READY native child renderer and live template update without respawn");
            }
            if(stage==4&&!view.interactable()){check(!real.isPickable(),"local entity pickability follows non-interactable projection");stage=5;RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_PICKING_DISABLED");}
            if(stage==5&&view.interactable()){check(real.isPickable(),"picking recovers after template update");stage=6;RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_PICKING_RESTORED");}
            if(stage==6&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)==12){
                stage=60;var id=real.getUUID();var playerId=mc.player.getUUID();var server=mc.getSingleplayerServer();server.execute(()->{
                    var source=server.overworld().getEntity(id);var actor=server.getPlayerList().getPlayer(playerId);check(source!=null&&actor!=null,"QA interaction actors still loaded");
                    if(source instanceof Mob mob)mob.setNoAi(true);
                    actor.connection.teleport(source.getX()+1.5,source.getY(),source.getZ(),actor.getYRot(),actor.getXRot());
                });
            }
            if(stage==60&&mc.player.distanceToSqr(real)<4){stage=7;RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_INTERACTION_SENT inside native reach");mc.gameMode.interact(mc.player,real,InteractionHand.MAIN_HAND);}
            if(stage==7&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)==13){stage=8;RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_INTERACTION_READY actual interaction event output");}
            if(stage==8&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)==15){
                stage=9;var id=real.getUUID();mc.getSingleplayerServer().execute(()->{
                    var living=mc.getSingleplayerServer().overworld().getEntity(id);
                    check(living!=null&&RealityMod.getInstance().getHolderBridge().ofEntity(living).get(com.reality.core.id.VariableId.parse("entitybrowser:charge"))==2,"selected-player change writes the exact entity self once");
                    RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_CHANGE_READY per-target causal change output and exact entity self");
                });
            }
            if(stage==9&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)==16){
                stage=10;firstClickTick=mc.level.getGameTime();mc.gameMode.interact(mc.player,real,InteractionHand.MAIN_HAND);mc.gameMode.interact(mc.player,real,InteractionHand.OFF_HAND);
            }
            if(stage==10&&mc.level.getGameTime()-firstClickTick>=6){check(com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)==16,"first click and offhand cannot complete two ordered steps");stage=11;mc.gameMode.interact(mc.player,real,InteractionHand.MAIN_HAND);}
            if(stage==11&&com.reality.neoforge.client.state.ClientObserverStateCache.getInstance().getRaw(san).orElse(-1)==17){stage=12;RealityMod.LOGGER.info("EXTERNAL_ENTITY_EDITOR_BROWSER_GAME_PASS saved inspector, spawn, native renderer, picking, interaction, per-target change and actual two-click ordered combination");}
        }
    }
    private static Entity dummy(Entity real){
        try{var manager=com.reality.neoforge.client.render.entity.ClientEntityVisualManager.getInstance();var field=manager.getClass().getDeclaredField("dummies");field.setAccessible(true);var failed=manager.getClass().getDeclaredField("failedTypes");failed.setAccessible(true);check(!((Set<?>)failed.get(manager)).contains("minecraft:villager"),"native replacement renderer did not fall back");return (Entity)((Map<?,?>)field.get(manager)).get(real.getUUID());}catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static void shot(Minecraft mc,String name){net.minecraft.client.Screenshot.grab(mc.gameDirectory,"canvas-"+name+".png",mc.getMainRenderTarget(),message->{});}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private ExternalEntityEditorSmoke(){}
}

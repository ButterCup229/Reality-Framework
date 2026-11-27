package com.reality.neoforge.client.media;

import com.reality.neoforge.network.creator.ItemAreaViewPayload;
import com.reality.neoforge.network.creator.ItemAreaViewReply;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Same current-camera frustum calculation as player glow. Transparent animation input is unrelated. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ClientItemAreaView {
    private static ItemAreaViewPayload pending;
    public static void accept(ItemAreaViewPayload payload){pending=payload;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){pending=null;}
    @SubscribeEvent public static void frame(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_SKY||pending==null)return;
        var request=pending;pending=null;var level=Minecraft.getInstance().level;
        if(level==null||!request.dimension().equals(level.dimension().location()))return;
        var camera=event.getCamera().getPosition();var frustum=new Frustum(event.getModelViewMatrix(),event.getProjectionMatrix());
        frustum.prepare(camera.x,camera.y,camera.z);
        var visible=new ArrayList<UUID>();
        for(var point:request.points())if(level.hasChunkAt(net.minecraft.core.BlockPos.containing(point.x(),point.y(),point.z()))
                &&frustum.isVisible(new AABB(point.x()-.5,point.y()-.5,point.z()-.5,point.x()+.5,point.y()+.5,point.z()+.5)))visible.add(point.token());
        PacketDistributor.sendToServer(new ItemAreaViewReply(request.revision(),visible));
    }
    private ClientItemAreaView(){}
}

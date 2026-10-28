package com.reality.neoforge.client.state;

import com.reality.core.creator.effect.CanvasStatusDisplay;
import com.reality.neoforge.network.creator.*;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.util.List;

@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ClientStatusDisplays {
    private static StatusDisplaysPayload current;
    private static final StatusDisplayInterest interest=new StatusDisplayInterest();
    private static Object snapshotLevel,snapshotConnection;
    private static StatusDisplaysPayload filteredPayload;
    private static long filteredTick=Long.MIN_VALUE;
    private static List<CanvasStatusDisplay> filtered=List.of();
    private ClientStatusDisplays(){}
    private static void clearSnapshot(){current=null;snapshotLevel=null;snapshotConnection=null;filteredPayload=null;filteredTick=Long.MIN_VALUE;filtered=List.of();}
    public static void clear(){clearSnapshot();interest.clear();}
    @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){clear();}
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event){
        var client=Minecraft.getInstance();
        var transition=interest.update(client.getConnection(),client.level,client.player!=null,!client.options.hideGui,client.screen instanceof com.reality.neoforge.client.ui.player.RealityPlayerScreen);
        if(transition.clearSnapshot())clearSnapshot();
        for(boolean enabled:transition.requests())net.neoforged.neoforge.network.PacketDistributor.sendToServer(new StatusDisplaySubscriptionPayload(enabled));
        syncLevel();
    }
    private static void syncLevel(){var client=Minecraft.getInstance();var level=client.level;if(current!=null&&(level!=snapshotLevel||client.getConnection()!=snapshotConnection||level==null||!current.dimension().equals(level.dimension().location().toString())))clearSnapshot();}
    public static void accept(StatusDisplaysPayload payload){var client=Minecraft.getInstance();var level=client.level;if(interest.activeFor(client.getConnection(),level)&&level!=null&&payload.dimension().equals(level.dimension().location().toString())){current=payload;snapshotLevel=level;snapshotConnection=client.getConnection();filteredPayload=null;}}
    public static List<CanvasStatusDisplay> entries(){
        syncLevel();var level=Minecraft.getInstance().level;if(current==null||level==null)return List.of();long now=level.getGameTime();
        if(filteredPayload!=current||filteredTick!=now){filtered=current.entries().stream().filter(e->!e.expired(now)).toList();filteredPayload=current;filteredTick=now;}
        return filtered;
    }
    public static int omitted(){syncLevel();return current==null?0:current.omitted();}
}

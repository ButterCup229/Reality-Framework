package com.reality.neoforge.client;

import com.reality.neoforge.network.creator.PlayerInputPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import java.util.*;

/** Observe subscribed gameplay keys only; vanilla controls keep their normal behavior. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class PlayerTriggerInput {
    private static Set<Integer> keys=Set.of();
    private static final Set<Integer> down=new HashSet<>();
    public static void bindings(Set<Integer> value){keys=Set.copyOf(value);reset(false);}
    private static boolean active(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.level!=null&&mc.screen==null&&mc.isWindowActive()&&!mc.isPaused()&&mc.player.isAlive()&&!mc.player.isSpectator();}
    private static void reset(boolean notify){if(!down.isEmpty()){down.clear();if(notify&&Minecraft.getInstance().getConnection()!=null)PacketDistributor.sendToServer(new PlayerInputPayload(-1,false));}}
    @SubscribeEvent public static void key(InputEvent.Key event){
        if(!active()){reset(true);return;}int key=event.getKey(),action=event.getAction();
        if(!keys.contains(key)||action==GLFW.GLFW_REPEAT)return;
        boolean changed=action==GLFW.GLFW_PRESS?down.add(key):action==GLFW.GLFW_RELEASE&&down.remove(key);
        if(changed)PacketDistributor.sendToServer(new PlayerInputPayload(key,action==GLFW.GLFW_PRESS));
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){if(!active())reset(true);}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){keys=Set.of();reset(false);}
    private PlayerTriggerInput(){}
}

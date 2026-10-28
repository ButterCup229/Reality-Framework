package com.reality.neoforge.client.state;

import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.neoforge.network.creator.BudgetDisplaysPayload;
import net.minecraft.client.Minecraft;
import java.util.List;

/** No local replenishment or cross-world persistence of server balances. */
public final class ClientBudgetDisplays {
    private static BudgetDisplaysPayload current;
    private static boolean subscribed;
    private ClientBudgetDisplays(){}
    public static void clear(){current=null;subscribed=false;}
    public static void syncLevel(){
        var level=Minecraft.getInstance().level;
        if(current!=null&&(level==null||!current.dimension().equals(level.dimension().location().toString())))current=null;
    }
    public static void tick(){
        syncLevel();var client=Minecraft.getInstance();if(client.player==null||client.getConnection()==null){clear();return;}
        boolean wanted=client.screen instanceof com.reality.neoforge.client.ui.player.RealityPlayerScreen
                ||!com.reality.neoforge.client.ui.hud.ClientHudConfig.getInstance().getPinnedBudgets().isEmpty();
        if(wanted!=subscribed){subscribed=wanted;if(!wanted)current=null;
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new com.reality.neoforge.network.creator.BudgetDisplaySubscriptionPayload(wanted));}
    }
    public static void accept(BudgetDisplaysPayload payload){
        var level=Minecraft.getInstance().level;
        if(subscribed&&level!=null&&payload.dimension().equals(level.dimension().location().toString()))current=payload;
    }
    public static List<CanvasBudgetDisplay> entries(){syncLevel();return current==null?List.of():current.entries();}
    public static int omitted(){syncLevel();return current==null?0:current.omitted();}
}

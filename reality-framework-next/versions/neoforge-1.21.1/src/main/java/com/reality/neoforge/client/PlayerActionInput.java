package com.reality.neoforge.client;

import com.reality.neoforge.creator.player.PlayerActions;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class PlayerActionInput {
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void input(MovementInputUpdateEvent event){
        var player=event.getEntity();
        if(!PlayerActions.canSprint(player))player.setSprinting(false);
        if(!PlayerActions.canSneak(player))event.getInput().shiftKeyDown=false;
        if(player.isPassenger()||PlayerActions.canMove(player))return;
        var input=event.getInput();input.forwardImpulse=0;input.leftImpulse=0;
        input.up=false;input.down=false;input.left=false;input.right=false;player.setSprinting(false);
    }
    private PlayerActionInput(){}
}

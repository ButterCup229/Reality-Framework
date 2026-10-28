package com.reality.neoforge.client;
import com.reality.neoforge.network.creator.ItemAirClickPayload;
import com.reality.neoforge.network.creator.BlueprintPickBlockPayload;
import com.reality.neoforge.item.blueprint.BlueprintBlocks;
import com.reality.neoforge.client.render.item.ClientBlueprintView;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class BlueprintClickInput {
    private BlueprintClickInput(){}
    @SubscribeEvent public static void input(InputEvent.InteractionKeyMappingTriggered event){
        var mc=Minecraft.getInstance();if(mc.screen!=null||mc.player==null||mc.level==null||mc.player.isSpectator())return;
        if(event.isPickBlock()&&mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit&&hit.getType()==HitResult.Type.BLOCK&&mc.level.getBlockState(hit.getBlockPos()).is(BlueprintBlocks.BLOCK.get())){
            // The client has only a public visual projection, not the item's initial data.
            // Ask the server to select/create the actual authored item instead of cloning NBT.
            PacketDistributor.sendToServer(new BlueprintPickBlockPayload(hit.getBlockPos()));event.setCanceled(true);event.setSwingHand(false);return;
        }
        if(!event.isAttack()||mc.player.isUsingItem()||mc.hitResult==null||mc.hitResult.getType()!=HitResult.Type.MISS)return;
        boolean shift=mc.player.isShiftKeyDown();var selected=ClientBlueprintView.resolve(mc.player.getMainHandItem()).orElse(null);
        if(selected!=null&&selected.capabilities().actions().contains(shift?"sneak_attack_air":"attack_air")){
            PacketDistributor.sendToServer(new ItemAirClickPayload(shift));event.setCanceled(true);event.setSwingHand(true);
        }
    }
}

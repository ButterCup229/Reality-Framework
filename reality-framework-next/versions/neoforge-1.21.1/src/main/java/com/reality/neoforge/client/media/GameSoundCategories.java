package com.reality.neoforge.client.media;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.*;

/** Source events already execute on the sound executor. Never move OpenAL work to the game thread. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class GameSoundCategories {
    @SubscribeEvent public static void staticSound(PlaySoundSourceEvent event){category(event);}
    @SubscribeEvent public static void streamedSound(PlayStreamingSourceEvent event){category(event);}
    private static void category(SoundEvent.SoundSourceEvent event){
        if(event.getChannel() instanceof GameSoundChannel channel)
            channel.reality$category(event.getSound() instanceof MediaPcmSound?"media":event.getSound().getSource().getName());
    }
    private GameSoundCategories(){}
}

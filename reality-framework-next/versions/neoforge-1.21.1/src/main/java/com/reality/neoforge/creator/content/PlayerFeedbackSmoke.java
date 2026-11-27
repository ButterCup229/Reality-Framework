package com.reality.neoforge.creator.content;

import com.mojang.authlib.GameProfile;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import com.reality.neoforge.network.entity.PlayerFeedbackPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

/** Client-only regression in the isolated world. Visible and hidden players occupy the exact same position. */
final class PlayerFeedbackSmoke {
    private static final class Dummy extends RemotePlayer {
        Dummy(ClientLevel level,String name){super(level,new GameProfile(UUID.randomUUID(),name));}
        void splash(){doWaterSplashEffect();}
    }
    private static final class Audio {
        int played;
        @SubscribeEvent public void played(PlaySoundEvent event){
            if(event.getSound()!=null&&event.getSound().getLocation().equals(SoundEvents.NOTE_BLOCK_BELL.value().getLocation())){
                played++;event.setSound(null);
            }
        }
    }
    static void verify(Minecraft mc)throws ReflectiveOperationException{
        var level=mc.level;var hidden=new Dummy(level,"RFHidden");var visible=new Dummy(level,"RFVisible");
        var pos=mc.player.position();hidden.setPos(pos);visible.setPos(pos);level.addEntity(hidden);level.addEntity(visible);
        var dim=level.dimension().location();var audio=new Audio();NeoForge.EVENT_BUS.register(audio);
        try{
            var pending=mc.particleEngine.getClass().getDeclaredField("particlesToAdd");pending.setAccessible(true);
            var particles=(Queue<?>)pending.get(mc.particleEngine);
            ClientPlayerViewCache.accept(new ClientboundPlayerViewPayload(dim,hidden.getUUID(),false,List.of(new ClientboundPlayerViewPayload.Entry("hide","hide","",0,true,0xffffff,0,"loaded",0,false))));
            int start=particles.size();hidden.splash();
            if(particles.size()!=start)throw new AssertionError("hidden splash generated movement particles");
            visible.splash();if(particles.size()<=start)throw new AssertionError("visible neighbour lost splash particles");
            var dust=new ClientboundLevelParticlesPacket(ParticleTypes.CLOUD,true,pos.x,pos.y,pos.z,0,0,0,0,1);
            start=particles.size();ClientPlayerViewRenderer.feedback(new PlayerFeedbackPayload(dim,hidden.getId(),hidden.getUUID(),dust));
            if(particles.size()!=start)throw new AssertionError("hidden landing packet played");
            ClientPlayerViewRenderer.feedback(new PlayerFeedbackPayload(dim,visible.getId(),visible.getUUID(),dust));
            if(particles.size()<=start)throw new AssertionError("visible landing packet did not play");
            var sound=new ClientboundSoundPacket(SoundEvents.NOTE_BLOCK_BELL,SoundSource.PLAYERS,pos.x,pos.y,pos.z,1,1,7);
            ClientPlayerViewRenderer.feedback(new PlayerFeedbackPayload(dim,hidden.getId(),hidden.getUUID(),sound));
            if(audio.played!=0)throw new AssertionError("hidden positional sound played");
            ClientPlayerViewRenderer.feedback(new PlayerFeedbackPayload(dim,visible.getId(),visible.getUUID(),sound));
            if(audio.played!=1)throw new AssertionError("co-located visible sound was suppressed");
            ClientPlayerViewCache.accept(new ClientboundPlayerViewPayload(dim,hidden.getUUID(),true,List.of()));
            ClientPlayerViewRenderer.feedback(new PlayerFeedbackPayload(dim,hidden.getId(),hidden.getUUID(),sound));
            if(audio.played!=2)throw new AssertionError("sound did not recover with visibility");
            RealityMod.LOGGER.info("OWNER_FEEDBACK_PASS hidden splash/dust/sound, co-located neighbour and recovery");
        }finally{
            NeoForge.EVENT_BUS.unregister(audio);ClientPlayerViewCache.remove(hidden.getUUID());
            level.removeEntity(hidden.getId(),Entity.RemovalReason.DISCARDED);level.removeEntity(visible.getId(),Entity.RemovalReason.DISCARDED);
        }
    }
    private PlayerFeedbackSmoke(){}
}

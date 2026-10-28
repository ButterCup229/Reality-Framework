package com.reality.neoforge.compat.voice;

import com.reality.common.creator.media.VoiceControlState;
import de.maxhenkel.voicechat.api.*;
import de.maxhenkel.voicechat.api.events.*;
import de.maxhenkel.voicechat.api.packets.Packet;
import java.util.function.Function;
import java.util.UUID;

/** Loaded by Simple Voice Chat's plugin discovery only. No microphone activation or configuration writes. */
@ForgeVoicechatPlugin
public final class RealityVoicePlugin implements VoicechatPlugin {
    private volatile VoiceGroups groups;
    private final Function<UUID,VoiceControlState.Policy> policies;
    private final VoiceAudioProcessor audio=new VoiceAudioProcessor();
    public RealityVoicePlugin(){this(VoiceControlRuntime::policy);}
    RealityVoicePlugin(Function<UUID,VoiceControlState.Policy> policies){this.policies=policies;}
    @Override public String getPluginId(){return "reality";}
    @Override public void registerEvents(EventRegistration events){
        events.registerEvent(VoicechatServerStartedEvent.class,e->{groups=new VoiceGroups(e.getVoicechat());VoiceControlRuntime.install(groups);});
        events.registerEvent(VoicechatServerStoppedEvent.class,e->{VoiceControlRuntime.install(null);groups=null;});
        events.registerEvent(MicrophonePacketEvent.class,e->{if(!policy(e.getSenderConnection()).send())e.cancel();});
        events.registerEvent(EntitySoundPacketEvent.class,this::sound);
        events.registerEvent(LocationalSoundPacketEvent.class,this::sound);
        events.registerEvent(StaticSoundPacketEvent.class,this::sound);
        events.registerEvent(VoiceDistanceEvent.class,e->{var p=policy(e.getSenderConnection());Double value=e.getPacket().isWhispering()?p.whisperDistance():p.distance();if(value!=null)e.setDistance(value==0?Float.MAX_VALUE:value.floatValue());});
        events.registerEvent(JoinGroupEvent.class,e->{if(locked(e.getConnection()))e.cancel();});
        events.registerEvent(LeaveGroupEvent.class,e->{if(locked(e.getConnection()))e.cancel();});
        events.registerEvent(ClientSoundEvent.class,e->{var raw=e.getRawAudio();var result=audio.input(raw);if(result!=raw)e.setRawAudio(result);});
        events.registerEvent(ClientVoicechatConnectionEvent.class,e->{if(!e.isConnected())audio.clear();});
        events.registerEvent(ClientReceiveSoundEvent.EntitySound.class,this::receive);
        events.registerEvent(ClientReceiveSoundEvent.LocationalSound.class,this::receive);
        events.registerEvent(ClientReceiveSoundEvent.StaticSound.class,this::receive);
    }
    private void receive(ClientReceiveSoundEvent e){
        var channel=e instanceof ClientReceiveSoundEvent.EntitySound?VoiceAudioProcessor.Channel.ENTITY:
                e instanceof ClientReceiveSoundEvent.LocationalSound?VoiceAudioProcessor.Channel.LOCATION:VoiceAudioProcessor.Channel.STATIC;
        var raw=e.getRawAudio();var result=audio.output(channel,e.getId(),raw);if(result!=raw)e.setRawAudio(result);
    }
    private <T extends Packet> void sound(SoundPacketEvent<T> event){
        var from=event.getSenderConnection();var to=event.getReceiverConnection();var sender=policy(from);var receiver=policy(to);
        UUID a=from==null?null:from.getPlayer().getUuid(),b=to==null?null:to.getPlayer().getUuid();
        if(!receiver.receive()||!sender.send()||!sender.permitsSendTo(b,b==null?null:VoiceControlRuntime.name(b))||!receiver.permitsReceiveFrom(a,a==null?null:VoiceControlRuntime.name(a)))event.cancel();
    }
    private VoiceControlState.Policy policy(VoicechatConnection c){return c==null?VoiceControlState.Policy.DEFAULT:policies.apply(c.getPlayer().getUuid());}
    private boolean locked(VoicechatConnection c){var g=groups;var p=policy(c).group();return g!=null&&c!=null&&!g.internalChange()&&p!=null&&p.locked()&&g.locked(c.getPlayer().getUuid());}
}

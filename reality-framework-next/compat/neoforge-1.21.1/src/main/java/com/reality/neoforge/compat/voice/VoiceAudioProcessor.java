package com.reality.neoforge.compat.voice;

import com.reality.common.creator.media.VoiceControlState;
import com.reality.common.creator.media.AudioEffectProcessor;
import com.reality.core.creator.media.AudioEffectChain;
import com.reality.core.creator.media.AudioEffectSettings;
import com.reality.neoforge.client.media.ClientGameSoundEffects;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Audio-thread DSP only. Each incoming stream has independent, bounded, short-lived history. */
final class VoiceAudioProcessor {
    enum Channel { ENTITY, LOCATION, STATIC }
    static final int MAX_STREAMS=128;
    private static final long RESET_GAP=250_000_000L,EXPIRE=2_000_000_000L;
    private record Key(Channel channel,UUID id) {}
    private static final class Stream {
        private VoicePitchShifter pitch;
        private final AudioEffectChain chain;
        private final AudioEffectChain busChain;
        private AudioEffectProcessor effects;
        private AudioEffectProcessor busEffects;
        private AudioEffectProcessor combined;
        Stream(AudioEffectChain chain,AudioEffectChain busChain){this.chain=chain;this.busChain=busChain;}
        private long last;
        private boolean started;
        synchronized short[] process(short[] input,double semitones,long now,double gain,double busGain){
            if(started&&now-last>RESET_GAP){pitch=null;effects=null;busEffects=null;combined=null;}
            last=now;started=true;
            short[] shifted=input;
            if(semitones!=0){if(pitch==null)pitch=new VoicePitchShifter();shifted=pitch.process(input,semitones);}
            if(chain.version()>=2||busChain.version()>=2){
                if(combined==null)combined=new AudioEffectProcessor(chain,busChain,48000,com.reality.neoforge.client.media.ClientAudioSidechains.BUS::level);
                return combined.process(shifted,gain,busGain);
            }
            if(!chain.effects().isEmpty()){if(effects==null)effects=new AudioEffectProcessor(chain,48000);shifted=effects.process(shifted);}
            if(!busChain.effects().isEmpty()){if(busEffects==null)busEffects=new AudioEffectProcessor(busChain,48000);shifted=busEffects.process(shifted);}
            return VoiceControlState.gain(VoiceControlState.gain(shifted,gain),busGain);
        }
    }
    private record Entry(Stream stream,long touched) {}
    private record Frame(Stream stream,double pitch,double gain,double busGain,long now) {
        short[] apply(short[] input){
            if(gain==0||busGain==0)return new short[input.length];
            if(stream!=null)return stream.process(input,pitch,now,gain,busGain);
            return VoiceControlState.gain(VoiceControlState.gain(input,gain),busGain);
        }
    }
    private final LinkedHashMap<Key,Entry> incoming=new LinkedHashMap<>(16,.75f,true);
    private final LongSupplier clock;
    private final Supplier<AudioEffectSettings> receiveBus;
    private final Supplier<AudioEffectSettings> sendBus;
    private AudioEffectSettings lastBus=AudioEffectSettings.DEFAULT;
    private AudioEffectSettings lastSendBus=AudioEffectSettings.DEFAULT;
    private Stream outgoing;
    private long revision=Long.MIN_VALUE;
    VoiceAudioProcessor(){this(System::nanoTime);}
    VoiceAudioProcessor(LongSupplier clock){this(clock,()->ClientGameSoundEffects.current("voice_chat_receive"),()->ClientGameSoundEffects.current("voice_chat_send"));}
    VoiceAudioProcessor(LongSupplier clock,Supplier<AudioEffectSettings> receiveBus){this(clock,receiveBus,()->AudioEffectSettings.DEFAULT);}
    VoiceAudioProcessor(LongSupplier clock,Supplier<AudioEffectSettings> receiveBus,Supplier<AudioEffectSettings> sendBus){this.clock=Objects.requireNonNull(clock);this.receiveBus=Objects.requireNonNull(receiveBus);this.sendBus=Objects.requireNonNull(sendBus);}
    short[] input(short[] input){var output=frame(null,null,true).apply(input);com.reality.neoforge.client.media.ClientAudioSidechains.BUS.publish(1,output);return output;}
    short[] output(Channel channel,UUID streamId,short[] input){var output=frame(Objects.requireNonNull(channel),streamId,false).apply(input);com.reality.neoforge.client.media.ClientAudioSidechains.BUS.publish(2,output);return output;}
    private synchronized Frame frame(Channel channel,UUID id,boolean send){
        var snapshot=ClientVoiceState.snapshot();
        var bus=send?sendBus.get():receiveBus.get();
        // A direction change resets only that direction's DSP history, never permission state.
        if(!send&&!bus.equals(lastBus)){incoming.clear();lastBus=bus;}
        if(send&&!bus.equals(lastSendBus)){outgoing=null;lastSendBus=bus;}
        if(snapshot.revision()!=revision){incoming.clear();outgoing=null;revision=snapshot.revision();}
        var state=snapshot.state();long now=clock.getAsLong();
        double gain=send?(state.send()?state.inputGain():0):(state.receive()?state.outputGain():0);
        double pitch=send?state.inputPitch():state.outputPitch();
        var chain=send?state.inputEffects():state.outputEffects();
        if(gain==0||bus.gain()==0||pitch==0&&chain.effects().isEmpty()&&bus.chain().effects().isEmpty())return new Frame(null,0,gain,bus.gain(),now);
        if(send){if(outgoing==null)outgoing=new Stream(chain,bus.chain());return new Frame(outgoing,pitch,gain,bus.gain(),now);}
        // The official API always identifies channels. Never merge an unknown stream with another speaker.
        if(id==null)return new Frame(null,0,gain,bus.gain(),now);
        var key=new Key(channel,id);var old=incoming.get(key);
        if(old==null){
            incoming.values().removeIf(entry->now-entry.touched()>EXPIRE);
            if(incoming.size()>=MAX_STREAMS)incoming.remove(incoming.keySet().iterator().next());
            old=new Entry(new Stream(chain,bus.chain()),now);
        }
        incoming.put(key,new Entry(old.stream(),now));
        return new Frame(old.stream(),pitch,gain,bus.gain(),now);
    }
    synchronized void clear(){incoming.clear();outgoing=null;revision=Long.MIN_VALUE;lastBus=AudioEffectSettings.DEFAULT;lastSendBus=AudioEffectSettings.DEFAULT;com.reality.neoforge.client.media.ClientAudioSidechains.BUS.clear();}
    synchronized int streams(){return incoming.size();}
}

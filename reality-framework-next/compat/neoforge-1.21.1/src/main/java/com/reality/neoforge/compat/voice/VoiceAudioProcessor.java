package com.reality.neoforge.compat.voice;

import com.reality.common.creator.media.VoiceControlState;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Audio-thread DSP only. Each incoming stream has independent, bounded, short-lived history. */
final class VoiceAudioProcessor {
    enum Channel { ENTITY, LOCATION, STATIC }
    static final int MAX_STREAMS=128;
    private static final long RESET_GAP=250_000_000L,EXPIRE=2_000_000_000L;
    private record Key(Channel channel,UUID id) {}
    private static final class Stream {
        private final VoicePitchShifter pitch=new VoicePitchShifter();
        private long last;
        private boolean started;
        synchronized short[] process(short[] input,double semitones,long now){
            if(started&&now-last>RESET_GAP)pitch.reset();
            last=now;started=true;
            return pitch.process(input,semitones);
        }
    }
    private record Entry(Stream stream,long touched) {}
    private record Frame(Stream stream,double pitch,double gain,long now) {
        short[] apply(short[] input){
            if(gain==0)return new short[input.length];
            short[] shifted=stream==null?input:stream.process(input,pitch,now);
            return VoiceControlState.gain(shifted,gain);
        }
    }
    private final LinkedHashMap<Key,Entry> incoming=new LinkedHashMap<>(16,.75f,true);
    private final LongSupplier clock;
    private Stream outgoing;
    private long revision=Long.MIN_VALUE;
    VoiceAudioProcessor(){this(System::nanoTime);}
    VoiceAudioProcessor(LongSupplier clock){this.clock=Objects.requireNonNull(clock);}
    short[] input(short[] input){return frame(null,null,true).apply(input);}
    short[] output(Channel channel,UUID streamId,short[] input){return frame(Objects.requireNonNull(channel),streamId,false).apply(input);}
    private synchronized Frame frame(Channel channel,UUID id,boolean send){
        var snapshot=ClientVoiceState.snapshot();
        if(snapshot.revision()!=revision){incoming.clear();outgoing=null;revision=snapshot.revision();}
        var state=snapshot.state();long now=clock.getAsLong();
        double gain=send?(state.send()?state.inputGain():0):(state.receive()?state.outputGain():0);
        double pitch=send?state.inputPitch():state.outputPitch();
        if(gain==0||pitch==0)return new Frame(null,0,gain,now);
        if(send){if(outgoing==null)outgoing=new Stream();return new Frame(outgoing,pitch,gain,now);}
        // The official API always identifies channels. Never merge an unknown stream with another speaker.
        if(id==null)return new Frame(null,0,gain,now);
        var key=new Key(channel,id);var old=incoming.get(key);
        if(old==null){
            incoming.values().removeIf(entry->now-entry.touched()>EXPIRE);
            if(incoming.size()>=MAX_STREAMS)incoming.remove(incoming.keySet().iterator().next());
            old=new Entry(new Stream(),now);
        }
        incoming.put(key,new Entry(old.stream(),now));
        return new Frame(old.stream(),pitch,gain,now);
    }
    synchronized void clear(){incoming.clear();outgoing=null;revision=Long.MIN_VALUE;}
    synchronized int streams(){return incoming.size();}
}

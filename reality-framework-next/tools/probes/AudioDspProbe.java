import com.reality.common.creator.media.AudioEffectProcessor;
import com.reality.core.creator.media.AudioEffectChain;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Offline capacity probe of the real PCM processor, not a game/FPS or listening test. */
public final class AudioDspProbe {
    private static volatile long checksum;
    private static AudioEffectChain.Effect effect(String type, Map<String,Double> values) {
        return new AudioEffectChain.Effect(type, values);
    }
    private static AudioEffectChain chain(AudioEffectChain.Effect... effects) {
        return new AudioEffectChain(3, List.of(effects));
    }
    // Counts retained numeric buffers only, excluding object headers, settings and JVM overhead.
    private static long buffers(Object object, Set<Object> seen) throws IllegalAccessException {
        if(object==null||!seen.add(object))return 0;
        if(object instanceof double[] array)return 8L*array.length;
        if(object instanceof float[] array)return 4L*array.length;
        if(object instanceof short[] array)return 2L*array.length;
        long total=0;
        if(object instanceof Object[] array){for(Object child:array)total+=buffers(child,seen);return total;}
        if(!object.getClass().getName().startsWith("com.reality.common.creator.media."))return 0;
        for(Class<?> type=object.getClass();type!=null&&type.getName().startsWith("com.reality.common.creator.media.");type=type.getSuperclass())
        for(var field:type.getDeclaredFields())if(!java.lang.reflect.Modifier.isStatic(field.getModifiers())&&!field.getType().isPrimitive()) {
            field.setAccessible(true);total+=buffers(field.get(object),seen);
        }
        return total;
    }
    private static long consume(AudioEffectProcessor[] streams, short[][] inputs, int packets) {
        long result=0;
        for(int p=0;p<packets;p++)for(var stream:streams) {
            var output=stream.process(inputs[p%inputs.length]);
            // Consume all output values; input changes between packets and is never modified.
            for(short sample:output)result+=sample;
        }
        checksum=result;return result;
    }
    public static void main(String[] args) throws IllegalAccessException {
        int count=Integer.parseInt(args[0]),rounds=Integer.parseInt(args[1]);
        if(count<1||count>128||rounds<3||rounds>20)throw new IllegalArgumentException("bounded probe only");
        var cases=new LinkedHashMap<String,AudioEffectChain>();
        cases.put("bypass",AudioEffectChain.EMPTY);
        cases.put("legacy_filters",new AudioEffectChain(1,List.of(effect("highpass",Map.of("cutoffHz",120d)),effect("lowpass",Map.of("cutoffHz",4000d)))));
        cases.put("voice_eq_dynamics",chain(effect("highpass2",Map.of("frequencyHz",85d)),effect("noise_gate",Map.of("thresholdDb",-50d)),effect("peaking_eq",Map.of("frequencyHz",2600d,"gainDb",2d)),effect("compressor",Map.of("makeupDb",2d)),effect("limiter",Map.of())));
        cases.put("hall_plus_voice",chain(effect("highpass2",Map.of("frequencyHz",85d)),effect("compressor",Map.of()),effect("reverb",Map.of("roomSize",.85,"decaySeconds",2.8)),effect("limiter",Map.of())));
        cases.put("pitch_formant",chain(effect("spectral_voice",Map.of("pitchSemitones",-3d,"formantSemitones",-2d))));
        cases.put("voice_repair",chain(effect("spectral_denoise",Map.of()),effect("dereverb",Map.of()),effect("deesser",Map.of())));
        cases.put("wpe_max_taps",chain(effect("dereverb",Map.of("taps",8d))));
        cases.put("multiband",chain(effect("multiband_compressor",Map.of())));
        byte[] ir=new byte[32768*2];var noise=new Random(891);
        for(int i=0;i<32768;i++){short sample=(short)(noise.nextGaussian()*1000*Math.exp(-i/5000d));ir[2*i]=(byte)sample;ir[2*i+1]=(byte)(sample>>>8);}
        cases.put("convolution_long_ir",chain(new AudioEffectChain.Effect("convolution",Map.of(),new com.reality.core.creator.media.AudioImpulse(22050,Base64.getEncoder().encodeToString(ir)),Map.of())));
        cases.put("advanced_stacked",chain(effect("spectral_denoise",Map.of()),effect("dereverb",Map.of()),effect("spectral_voice",Map.of("pitchSemitones",-3d,"formantSemitones",-2d)),effect("deesser",Map.of()),effect("multiband_compressor",Map.of()),cases.get("convolution_long_ir").effects().getFirst(),effect("limiter",Map.of())));
        if(args.length>2&&!args[2].equals("all")){
            if(!cases.containsKey(args[2]))throw new IllegalArgumentException("Unknown probe scenario");
            cases.entrySet().removeIf(e->!e.getKey().equals(args[2]));
        }
        var inputs=new short[50][960];var random=new Random(32031);
        for(int p=0;p<inputs.length;p++)for(int i=0;i<960;i++)inputs[p][i]=(short)(6000*Math.sin((p*960+i)*2*Math.PI*211/48000)+(random.nextDouble()-.5)*2000);
        var bean=ManagementFactory.getThreadMXBean();ThreadMXBean allocation=bean instanceof ThreadMXBean t?t:null;
        if(allocation!=null&&allocation.isThreadAllocatedMemorySupported()&&!allocation.isThreadAllocatedMemoryEnabled())allocation.setThreadAllocatedMemoryEnabled(true);
        if(bean.isThreadCpuTimeSupported()&&!bean.isThreadCpuTimeEnabled())bean.setThreadCpuTimeEnabled(true);
        long id=Thread.currentThread().threadId();var reports=new ArrayList<String>();
        for(var entry:cases.entrySet()) {
            var streams=new AudioEffectProcessor[count];
            for(int i=0;i<count;i++)streams[i]=new AudioEffectProcessor(entry.getValue(),48000);
            consume(streams,inputs,500); // Ten seconds of audio per stream, untimed warmup.
            var wall=new double[rounds];var cpu=new double[rounds];var allocated=new double[rounds];
            var perPacket=new double[rounds*100];int sampleAt=0;
            for(int r=0;r<rounds;r++) {
                long bytes=allocation==null?-1:allocation.getThreadAllocatedBytes(id);
                long cpuStart=bean.isCurrentThreadCpuTimeSupported()?bean.getCurrentThreadCpuTime():-1;
                long start=System.nanoTime();
                for(int p=0;p<100;p++) {
                    long t=System.nanoTime();long sum=0;
                    for(var stream:streams)for(short x:stream.process(inputs[p%50]))sum+=x;
                    checksum=sum;perPacket[sampleAt++]=(System.nanoTime()-t)/1e6;
                }
                wall[r]=(System.nanoTime()-start)/1e6;
                cpu[r]=cpuStart<0?-1:(bean.getCurrentThreadCpuTime()-cpuStart)/1e6;
                allocated[r]=bytes<0?-1:(allocation.getThreadAllocatedBytes(id)-bytes)/100d;
            }
            Arrays.sort(perPacket);
            long retained=buffers(streams,Collections.newSetFromMap(new IdentityHashMap<>()));
            reports.add("{\"case\":\""+entry.getKey()+"\",\"roundWallMs\":"+Arrays.toString(wall)+",\"roundThreadCpuMs\":"+Arrays.toString(cpu)+",\"retainedNumericBufferBytes\":"+retained+",\"allocatedBytesPerGroup\":"+Arrays.toString(allocated)+",\"groupMedianMs\":"+perPacket[perPacket.length/2]+",\"groupP95Ms\":"+perPacket[(int)(perPacket.length*.95)]+",\"groupMaxMs\":"+perPacket[perPacket.length-1]+"}");
        }
        System.out.println("{\"sampleRate\":48000,\"packetFrames\":960,\"packetDeadlineMs\":20,\"streams\":"+count+",\"rounds\":"+rounds+",\"groupsPerRound\":100,\"checksum\":"+checksum+",\"results\":["+String.join(",",reports)+"]}");
    }
}

package com.reality.common.creator.media;

import com.reality.core.creator.media.*;
import com.reality.common.creator.schema.CreatorJson;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AudioDspExtendedTest {
    static AudioEffectChain chain(String type,Map<String,Double> p){return new AudioEffectChain(Math.max(2,AudioEffectTypes.requiredVersion(type)),List.of(new AudioEffectChain.Effect(type,p)));}
    static double amplitude(short[] data,int start){double sum=0;for(int i=start;i<data.length;i++)sum+=(double)data[i]*data[i];return Math.sqrt(sum/(data.length-start));}
    static short[] tone(int rate,double hz,double level){short[] a=new short[rate];for(int i=0;i<a.length;i++)a[i]=(short)(level*Math.sin(i*2*Math.PI*hz/rate));return a;}
    @Test void equalizerGainNotchAndShelfAreMeasuredAtMultipleRates(){
        for(int rate:new int[]{22050,44100,48000}){
            var input=tone(rate,1000,1500);double dry=amplitude(input,rate/2);
            var peak=new AudioEffectProcessor(chain("peaking_eq",Map.of("frequencyHz",1000d,"gainDb",12d,"q",2d)),rate).process(input);
            assertEquals(12,20*Math.log10(amplitude(peak,rate/2)/dry),.05);
            var notch=new AudioEffectProcessor(chain("notch",Map.of("frequencyHz",1000d,"q",8d)),rate).process(input);
            assertTrue(amplitude(notch,rate/2)<dry*.005);
            var bass=tone(rate,50,1500);var shelf=new AudioEffectProcessor(chain("low_shelf",Map.of("frequencyHz",1000d,"gainDb",6d)),rate).process(bass);
            assertEquals(6,20*Math.log10(amplitude(shelf,rate/2)/amplitude(bass,rate/2)),.15);
        }
    }
    @Test void preciseFiltersHaveSteeperRejectionWithoutChangingLegacyFilters(){
        var high=tone(48000,8000,12000);
        double old=amplitude(new AudioEffectProcessor(AudioEffectsTest.chain("lowpass",Map.of("cutoffHz",800d)),48000).process(high),24000);
        double fine=amplitude(new AudioEffectProcessor(chain("lowpass2",Map.of("frequencyHz",800d,"stages",2d)),48000).process(high),24000);
        assertTrue(fine<old*.02);
        assertEquals(AudioEffectsTest.chain("lowpass",Map.of()),CreatorJson.JSON.fromJson("{\"version\":1,\"effects\":[{\"type\":\"lowpass\",\"parameters\":{}}]}",AudioEffectChain.class));
    }
    @Test void compressorGateLimiterAndHeadroomHavePhysicalEffects(){
        var input=new short[48000];Arrays.fill(input,(short)20000);
        var compressor=new AudioEffectProcessor(chain("compressor",Map.of("thresholdDb",-20d,"ratio",4d,"kneeDb",0d)),48000);
        var compressed=compressor.process(input);
        double expected=Math.pow(10,(-20+(20*Math.log10(20000/32768d)+20)/4)/20)*32768;
        assertEquals(expected,compressed[47000],2);
        var gate=new AudioEffectProcessor(chain("noise_gate",Map.of("thresholdDb",-30d)),48000);
        short[] quiet=new short[96000];Arrays.fill(quiet,(short)10);assertEquals(0,gate.process(quiet)[95000]);
        short[] limited=new AudioEffectProcessor(chain("limiter",Map.of("ceilingDb",-6d)),48000).process(input);
        for(short s:limited)assertTrue(Math.abs((int)s)<=16423);
        var boost=chain("gain_db",Map.of("gainDb",12d));
        var settings=new AudioEffectSettings(.1,0,boost);var reduced=new AudioPcmProcessor(settings,48000).process(new short[]{20000});
        assertEquals(Math.round(20000*Math.pow(10,.6)*.1),reduced[0]); // no intermediate clipping
    }
    @Test void everyEffectIsPartitionInvariantIsolatedAndRoundTrips(){
        var random=new Random(17);short[] input=new short[10003];for(int i=0;i<input.length;i++)input[i]=(short)(random.nextInt(8001)-4000);
        var original=input.clone();
        for(String type:AudioEffectTypes.specs().keySet()){
            var c=chain(type,Map.of());assertEquals(c,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(c),AudioEffectChain.class));
            var whole=new AudioEffectProcessor(c,48000).process(input);var actual=new short[input.length];
            var split=new AudioEffectProcessor(c,48000);
            for(int at=0;at<input.length;at+=127){var chunk=split.process(Arrays.copyOfRange(input,at,Math.min(input.length,at+127)));System.arraycopy(chunk,0,actual,at,chunk.length);}
            assertArrayEquals(whole,actual,type);assertArrayEquals(original,input,type);
            assertArrayEquals(new short[2000],new AudioEffectProcessor(c,48000).process(new short[2000]),type);
        }
    }
    @Test void extremaRemainFiniteWithBoundedStateAtAllRates()throws Exception{
        var field=AudioEffectProcessor.class.getDeclaredField("stages");field.setAccessible(true);
        for(int rate:new int[]{8000,22050,48000,192000})for(var entry:AudioEffectTypes.specs().entrySet())for(boolean max:new boolean[]{false,true}){
            var p=new HashMap<String,Double>();entry.getValue().parameters().forEach((key,v)->p.put(key,max?v.max():v.min()));
            var stages=(AudioStage[])field.get(new AudioEffectProcessor(chain(entry.getKey(),p),rate));
            for(int i=0;i<rate/5;i++){double s=i%71==0?.05:0;for(var stage:stages)s=stage.apply(s);assertTrue(Double.isFinite(s),entry.getKey());assertTrue(Math.abs(s)<1e6,entry.getKey());}
        }
    }
    @Test void reverbProducesDenseDecayingTailAndNoPacketLengthDrift(){
        int rate=22050;short[] impulse=new short[rate*5];impulse[0]=20000;
        var dsp=new AudioEffectProcessor(chain("reverb",Map.of("mix",1d,"decaySeconds",1.5,"preDelayMs",20d)),rate);
        var tail=dsp.process(impulse);assertEquals(impulse.length,tail.length);
        for(int i=0;i<400;i++)assertEquals(0,tail[i]);
        int nonzero=0;for(int i=rate/4;i<rate;i++)if(tail[i]!=0)nonzero++;assertTrue(nonzero>rate/4);
        assertTrue(amplitude(Arrays.copyOfRange(tail,rate*3,rate*4),0)<amplitude(Arrays.copyOfRange(tail,rate/4,rate),0)*.25);
    }
    @Test void versionBudgetsAndIntegerParametersRejectMalformedCapabilities(){
        assertThrows(IllegalArgumentException.class,()->chain("lowpass2",Map.of("stages",1.5)));
        assertThrows(IllegalArgumentException.class,()->chain("bitcrusher",Map.of("bits",8.5)));
        var reverb=new AudioEffectChain.Effect("reverb",Map.of());assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(2,Collections.nCopies(3,reverb)));
        var eq=new AudioEffectChain.Effect("peaking_eq",Map.of());assertEquals(16,new AudioEffectChain(2,Collections.nCopies(16,eq)).effects().size());
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(2,Collections.nCopies(17,eq)));
        assertThrows(RuntimeException.class,()->CreatorJson.JSON.fromJson("{\"version\":1,\"effects\":[{\"type\":\"reverb\",\"parameters\":{}}]}",AudioEffectChain.class));
    }
}

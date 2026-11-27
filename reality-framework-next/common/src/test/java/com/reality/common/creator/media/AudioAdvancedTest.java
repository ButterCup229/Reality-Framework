package com.reality.common.creator.media;

import com.reality.core.creator.media.*;
import com.reality.common.creator.media.dsp.*;
import com.reality.common.creator.schema.CreatorJson;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class AudioAdvancedTest {
    static AudioEffectChain chain(String type,Map<String,Double> p){return new AudioEffectChain(3,List.of(new AudioEffectChain.Effect(type,p)));}
    static double rms(short[] x,int from){double sum=0;for(int i=from;i<x.length;i++)sum+=(double)x[i]*x[i];return Math.sqrt(sum/(x.length-from));}
    static short[] tone(double hz,int seconds){short[] x=new short[48000*seconds];for(int i=0;i<x.length;i++)x[i]=(short)(6000*Math.sin(i*2*Math.PI*hz/48000));return x;}
    @Test void fftMatchesIndependentDftAndNormalizesInverse(){
        var random=new Random(26);for(int n:new int[]{8,32,128}){
            double[] r=new double[n],im=new double[n],er=new double[n],ei=new double[n];for(int i=0;i<n;i++){r[i]=random.nextDouble()-.5;im[i]=random.nextDouble()-.5;}
            var original=r.clone();var originalI=im.clone();
            for(int k=0;k<n;k++)for(int j=0;j<n;j++){double a=2*Math.PI*k*j/n;er[k]+=r[j]*Math.cos(a)+im[j]*Math.sin(a);ei[k]+=im[j]*Math.cos(a)-r[j]*Math.sin(a);}
            var fft=new AudioFft(n);fft.forward(r,im);assertArrayEquals(er,r,1e-9);assertArrayEquals(ei,im,1e-9);fft.inverse(r,im);assertArrayEquals(original,r,1e-10);assertArrayEquals(originalI,im,1e-10);
        }
    }
    @Test void wpeMatchesUnmodifiedNaraReferenceRecurrence()throws Exception{
        try(var stream=getClass().getResourceAsStream("/audio/wpe-reference.json")){
            assertNotNull(stream);var fixture=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();var wpe=new OnlineWpe(6,4,3,.999);
            for(var element:fixture.getAsJsonArray("frames")){var f=element.getAsJsonObject();double[] r=new double[6],im=new double[6];for(int i=0;i<6;i++){r[i]=f.getAsJsonArray("real").get(i).getAsDouble();im[i]=f.getAsJsonArray("imag").get(i).getAsDouble();}wpe.process(r,im,1);for(int i=0;i<6;i++){assertEquals(f.getAsJsonArray("expectedReal").get(i).getAsDouble(),r[i],1e-8);assertEquals(f.getAsJsonArray("expectedImag").get(i).getAsDouble(),im[i],1e-8);}}
        }
    }
    @Test void spectralIdentityAndFinitePlaybackRetainStartAndEnd()throws Exception{
        var input=tone(750,1);byte[] raw=new byte[input.length*2];for(int i=0;i<input.length;i++){raw[2*i]=(byte)input[i];raw[2*i+1]=(byte)(input[i]>>>8);}
        for(String type:List.of("spectral_voice","spectral_denoise","dereverb","convolution")){
            var p=switch(type){case "spectral_denoise"->Map.of("reductionDb",0d);case "dereverb"->Map.of("strength",0d);case "convolution"->Map.of("mix",1d);default->Map.<String,Double>of();};
            var settings=new AudioEffectSettings(1,0,chain(type,p));
            try(var stream=new AudioProcessedPcmStream(new ByteArrayInputStream(raw),new AudioPcmProcessor(settings,48000))){byte[] actual=stream.readAllBytes();assertEquals(raw.length,actual.length,type);for(int i=0;i<input.length;i++){short value=(short)((actual[2*i]&255)|(actual[2*i+1]<<8));assertEquals(input[i],value,2,type+" sample "+i);}}
        }
    }
    @Test void convolutionMatchesTimeDomainReferenceAcrossPartitions(){
        short[] kernel={16000,8000,0,-4000};byte[] bytes=new byte[kernel.length*2];for(int i=0;i<kernel.length;i++){bytes[2*i]=(byte)kernel[i];bytes[2*i+1]=(byte)(kernel[i]>>>8);}
        var effect=new AudioEffectChain.Effect("convolution",Map.of("mix",1d,"normalize",0d),new AudioImpulse(48000,Base64.getEncoder().encodeToString(bytes)),Map.of());
        var dsp=new AudioEffectProcessor(new AudioEffectChain(3,List.of(effect)),48000);var random=new Random(55);short[] input=new short[4000];for(int i=0;i<3000;i++)input[i]=(short)(random.nextInt(4000)-2000);var out=dsp.process(input);
        for(int i=512;i<out.length;i++){double expected=0;for(int j=0;j<kernel.length;j++)if(i-512-j>=0)expected+=input[i-512-j]*kernel[j]/32768d;assertEquals(Math.round(expected),out[i],1);}
    }
    @Test void pitchMovesFrequencyAndFormantChangesEnvelope(){
        var input=tone(440,2);var output=new AudioEffectProcessor(chain("spectral_voice",Map.of("pitchSemitones",12d,"preserveFormants",0d)),48000).process(input);
        assertTrue(power(output,880)>power(output,440)*20,"octave moved the tone");
        short[] vowel=new short[96000];for(int i=0;i<vowel.length;i++){double x=0;for(int harmonic=1;harmonic<40;harmonic++){double hz=harmonic*120,weight=Math.exp(-Math.pow((hz-900)/250,2))+.4*Math.exp(-Math.pow((hz-2400)/350,2));x+=weight*Math.sin(2*Math.PI*hz*i/48000);}vowel[i]=(short)(x*1800);}
        var shifted=new AudioEffectProcessor(chain("spectral_voice",Map.of("formantSemitones",6d)),48000).process(vowel);
        double before=power(vowel,1200)/Math.max(1,power(vowel,840)),after=power(shifted,1200)/Math.max(1,power(shifted,840));assertTrue(after>before*2,"formant envelope moved independently");
    }
    static double power(short[] x,double hz){double r=0,im=0;for(int i=24000;i<x.length;i++){r+=x[i]*Math.cos(2*Math.PI*hz*i/48000);im+=x[i]*Math.sin(2*Math.PI*hz*i/48000);}return r*r+im*im;}
    @Test void denoiseDeesserAndMultibandChangeActualSignal(){
        var random=new Random(51);short[] noise=new short[48000];for(int i=0;i<noise.length;i++)noise[i]=(short)(random.nextGaussian()*100);
        var clean=new AudioEffectProcessor(chain("spectral_denoise",Map.of("noiseFloorDb",-45d,"adaptation",0d,"reductionDb",18d)),48000).process(noise);assertTrue(rms(clean,24000)<rms(noise,24000)*.65);
        var high=tone(9000,1);var deessed=new AudioEffectProcessor(chain("deesser",Map.of("thresholdDb",-35d)),48000).process(high);assertTrue(rms(deessed,24000)<rms(high,24000)*.65);
        var low=tone(100,1);var compressed=new AudioEffectProcessor(chain("multiband_compressor",Map.of("lowThresholdDb",-35d,"lowRatio",10d,"midRatio",1d,"highRatio",1d)),48000).process(low);assertTrue(rms(compressed,24000)<rms(low,24000)*.7);
    }
    @Test void externalSidechainExpiresAndDoesNotNeedRecording(){
        long[] now={0};var bus=new AudioSidechainBus(()->now[0]);short[] talking=new short[960];Arrays.fill(talking,(short)20000);bus.publish(2,talking);assertTrue(bus.level(2)>.5);assertEquals(0,bus.level(1));
        var dsp=new AudioEffectProcessor(chain("sidechain_compressor",Map.of("detector",2d)),AudioEffectChain.EMPTY,48000,bus::level);short[] input=new short[48000];Arrays.fill(input,(short)5000);assertTrue(dsp.process(input)[47999]<1000);
        now[0]=201_000_000;assertEquals(0,bus.level(2));assertTrue(dsp.process(input)[47999]>4500);bus.publish(1,talking);bus.clear();assertEquals(0,bus.level(1));
    }
    @Test void automationUsesSampleClockAndPersistsWithoutMutatingInputs(){
        var curve=List.of(new AudioAutomation.Point(0,-12),new AudioAutomation.Point(1,0));var effect=new AudioEffectChain.Effect("gain_db",Map.of(),null,Map.of("gainDb",curve));var chain=new AudioEffectChain(3,List.of(effect));
        assertEquals(chain,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(chain),AudioEffectChain.class));assertThrows(IllegalArgumentException.class,()->new AudioEffectChain(2,List.of(effect)));
        short[] input=new short[48001];Arrays.fill(input,(short)10000);var whole=new AudioEffectProcessor(chain,48000).process(input);assertEquals(2512,whole[0],1);assertEquals(10000,whole[48000]);
        var split=new AudioEffectProcessor(chain,48000);short[] actual=new short[input.length];for(int at=0;at<input.length;at+=960){var part=split.process(Arrays.copyOfRange(input,at,Math.min(input.length,at+960)));System.arraycopy(part,0,actual,at,part.length);}assertArrayEquals(whole,actual);
        assertThrows(IllegalArgumentException.class,()->new AudioEffectChain.Effect("reverb",Map.of(),null,Map.of("mix",curve)));
    }
    @Test void seekAutomationTracksSignalTimeAcrossSpectralDelay()throws Exception{
        var gain=new AudioEffectChain.Effect("gain_db",Map.of(),null,Map.of("gainDb",List.of(new AudioAutomation.Point(0,-12),new AudioAutomation.Point(1,0))));
        var effects=new AudioEffectChain(3,List.of(new AudioEffectChain.Effect("spectral_voice",Map.of()),gain));
        var input=new byte[4800*2];for(int i=0;i<input.length;i+=2){input[i]=0x10;input[i+1]=0x27;}
        try(var stream=new AudioProcessedPcmStream(new ByteArrayInputStream(input),new AudioPcmProcessor(new AudioEffectSettings(1,0,effects),48000,s->0,.5))){
            byte[] result=stream.readAllBytes();assertEquals(input.length,result.length);
            for(int sample:new int[]{0,1200,4700}){short actual=(short)((result[2*sample]&255)|(result[2*sample+1]<<8));double db=-12+12*(.5+sample/48000d);assertEquals(Math.round(10000*Math.pow(10,db/20)),actual,3);}
        }
    }
    @Test void mediaDetectorFollowsPlaybackPositionAndDuckingIgnoresReadAhead(){
        var levels=new AudioPlaybackLevels(48000,2);byte[] pcm=new byte[48000*4];for(int i=48000*2;i<pcm.length;i+=2){pcm[i]=0x20;pcm[i+1]=0x4e;}levels.append(pcm);
        assertEquals(0,levels.at(.5));assertEquals(20000/32768d,levels.at(1.2),1e-6);assertEquals(0,levels.at(2.2));
        var bus=new AudioSidechainBus();bus.mediaLevel(.6);
        var settings=new AudioEffectSettings(1,0,chain("sidechain_compressor",Map.of("detector",3d)));
        assertTrue(AudioMediaDynamics.buffered(settings).chain().effects().isEmpty());
        var dynamics=new AudioMediaDynamics(settings,bus::level,0);
        assertEquals(1,dynamics.update(0));double duck=dynamics.update(.1);assertTrue(duck<.25);assertEquals(duck,dynamics.update(.1));
        bus.mediaLevel(0);for(int i=2;i<=20;i++)duck=dynamics.update(i*.1);assertTrue(duck>.95);
        var bad=new AudioEffectSettings(1,0,new AudioEffectChain(3,List.of(settings.chain().effects().getFirst(),new AudioEffectChain.Effect("distortion",Map.of()))));
        assertThrows(IllegalArgumentException.class,bad::validateMediaStream);
    }
    @Test void neutralSpectralVoicePreservesNyquistComponent(){
        short[] pcm=new short[10000];for(int i=0;i<pcm.length;i++)pcm[i]=(short)(i%2==0?9000:-9000);
        var dsp=new AudioEffectProcessor(chain("spectral_voice",Map.of()),48000);var output=dsp.process(pcm);
        for(int i=4096;i<pcm.length;i++)assertEquals(pcm[i-dsp.latencyFrames()],output[i],1);
    }
}

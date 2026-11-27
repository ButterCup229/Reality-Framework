package com.reality.core.creator.media;

import java.util.Base64;

/** Mono, little-endian PCM16 IR embedded in the bounded parameter preset, never a path or URL. */
public record AudioImpulse(int sampleRate,String pcm16) {
    public static final int MAX_SAMPLES=32768;
    public AudioImpulse {
        if(sampleRate<8000||sampleRate>48000||pcm16==null||pcm16.length()>87384)throw new IllegalArgumentException("IR 参数或大小无效");
        byte[] data;
        try{data=Base64.getDecoder().decode(pcm16);}catch(IllegalArgumentException e){throw new IllegalArgumentException("IR 不是有效 Base64",e);}
        if(data.length==0||data.length>MAX_SAMPLES*2||data.length>sampleRate*3||(data.length&1)!=0||!Base64.getEncoder().encodeToString(data).equals(pcm16))throw new IllegalArgumentException("IR 需要规范的有界 PCM16，时长最多 1.5 秒");
    }
    public static AudioImpulse identity(){return new AudioImpulse(22050,"/38=");}
}

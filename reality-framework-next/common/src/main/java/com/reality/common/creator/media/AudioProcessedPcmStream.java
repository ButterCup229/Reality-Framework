package com.reality.common.creator.media;

import java.io.*;

/** Finite PCM16 source with lookahead compensation for spectral/convolution latency.
 * Emits exactly the input length, including the delayed end; keeps at most one small block. */
public final class AudioProcessedPcmStream extends InputStream {
    private final InputStream source;private final AudioPcmProcessor processor;
    private byte[] pending=new byte[0];private int at,skip,tail;private boolean eof,closed;
    public AudioProcessedPcmStream(InputStream source,AudioPcmProcessor processor){this.source=java.util.Objects.requireNonNull(source);this.processor=java.util.Objects.requireNonNull(processor);skip=processor.latencyFrames()*2;tail=skip;}
    private boolean refill()throws IOException{
        while(at>=pending.length){
            if(closed)return false;byte[] bytes=eof?new byte[0]:source.readNBytes(4096);
            if((bytes.length&1)!=0)throw new IOException("Incomplete PCM16 sample");
            if(bytes.length==0){eof=true;if(tail==0)return false;int count=Math.min(4096,tail);tail-=count;bytes=new byte[count];}
            pending=processor.processLittleEndian16(bytes);at=Math.min(skip,pending.length);skip-=at;
        }return true;
    }
    public int read()throws IOException{return refill()?pending[at++]&255:-1;}
    public int read(byte[] target,int offset,int count)throws IOException{
        java.util.Objects.checkFromIndexSize(offset,count,target.length);if(count==0)return 0;if(!refill())return -1;
        int n=Math.min(count,pending.length-at);System.arraycopy(pending,at,target,offset,n);at+=n;return n;
    }
    public void close()throws IOException{closed=true;pending=new byte[0];source.close();}
}

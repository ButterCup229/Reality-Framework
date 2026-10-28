package com.reality.neoforge.client.peek;

import java.io.ByteArrayOutputStream;
import java.util.zip.*;

/** Lossless CPU backing; only the region being uploaded is decoded, never the whole cache per frame. */
public final class PeekVertexData {
    private final byte[] stored;
    private final int length;
    private final boolean compressed;
    public PeekVertexData(byte[] raw){
        length=raw.length;
        var encoder=new Deflater(Deflater.BEST_SPEED);
        byte[] encoded;
        try{
            encoder.setInput(raw);encoder.finish();
            var output=new ByteArrayOutputStream();var block=new byte[8192];
            while(!encoder.finished()){int size=encoder.deflate(block);output.write(block,0,size);}
            encoded=output.toByteArray();
        }finally{encoder.end();}
        compressed=encoded.length<raw.length;
        stored=compressed?encoded:raw.clone();
    }
    public int size(){return length;}
    public int storedSize(){return stored.length;}
    public byte[] unpack(){
        if(!compressed)return stored; // Internal read-only data; batching never modifies its source.
        var decoder=new Inflater();
        try{
            decoder.setInput(stored);var result=new byte[length];int offset=0;
            while(!decoder.finished()&&offset<length){
                int count=decoder.inflate(result,offset,length-offset);
                if(count==0)throw new IllegalStateException("Truncated vertex backing");
                offset+=count;
            }
            if(offset!=length||!decoder.finished())throw new IllegalStateException("Invalid vertex backing length");
            return result;
        }catch(DataFormatException e){throw new IllegalStateException("Corrupt vertex backing",e);}
        finally{decoder.end();}
    }
}

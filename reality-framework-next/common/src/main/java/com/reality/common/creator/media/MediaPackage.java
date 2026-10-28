package com.reality.common.creator.media;

import java.io.*;
import java.nio.*;
import java.util.*;
import javax.imageio.ImageIO;

/** RFM1: bounded JPEG/PNG frames + signed 16-bit little-endian mono PCM, no executable codecs. */
public final class MediaPackage {
    public static final int MAX_BYTES=10*1024*1024, RATE=22050, MAX_SECONDS=180;
    public record Frame(int offset,int length){}
    private final byte[] bytes;private final List<Frame> frames;private final boolean image;
    public final int width,height,fps,audioOffset,audioLength;public final double seconds;
    private MediaPackage(byte[] b,int w,int h,int f,double s,int ao,int al,List<Frame> frames,boolean image){bytes=b;width=w;height=h;fps=f;seconds=s;audioOffset=ao;audioLength=al;this.frames=List.copyOf(frames);this.image=image;}
    public static MediaPackage read(byte[] bytes) throws IOException {
        if(bytes.length<32||bytes.length>MAX_BYTES)throw new IOException("媒体包容量无效（最多 10 MiB）");
        try{
            var b=ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
            int magic=b.getInt();boolean image=magic==0x52464931;if(magic!=0x52464d31&&!image)throw new IOException("不是 RFM1／RFI1 媒体包");
            int w=b.getInt(),h=b.getInt(),fps=b.getInt(),ms=b.getInt(),count=b.getInt(),rate=b.getInt(),audio=b.getInt();
            if(ms<1||ms>MAX_SECONDS*1000||fps<1||fps>30||count<0||count>MAX_SECONDS*30||rate!=RATE||audio<0||audio%2!=0
                    ||audio>RATE*2*MAX_SECONDS||audio>bytes.length-32||Math.abs(audio/(double)(RATE*2)-ms/1000.0)>0.12&&audio>0)
                throw new IOException("媒体时长、帧数或音轨无效");
            if(image?(w<1||h<1||w>1920||h>1080||count!=1||fps!=1||ms!=1000||audio!=0):count==0?(w!=0||h!=0||audio==0):(w<1||h<1||w>1280||h>720||count!=(int)Math.ceil(ms*fps/1000.0)))throw new IOException("画面尺寸或帧数与时长不符");
            b.position(32+audio);var frames=new ArrayList<Frame>();
            for(int i=0;i<count;i++){int size=b.getInt();if(size<1||size>(image?8:1)*1024*1024||size>b.remaining())throw new IOException("画面容量无效");int offset=b.position();
                try(var in=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes,offset,size))){var readers=ImageIO.getImageReaders(in);if(!readers.hasNext())throw new IOException("视频帧不是图片");var r=readers.next();try{r.setInput(in);if(!Set.of("JPEG","PNG").contains(r.getFormatName().toUpperCase(Locale.ROOT))||r.getWidth(0)!=w||r.getHeight(0)!=h)throw new IOException("视频帧尺寸或类型不符");}finally{r.dispose();}}
                frames.add(new Frame(offset,size));b.position(offset+size);
            }
            if(b.hasRemaining())throw new IOException("媒体包含未识别尾部");
            return new MediaPackage(bytes,w,h,fps,ms/1000.0,32,audio,frames,image);
        }catch(BufferUnderflowException|IllegalArgumentException e){throw new IOException("媒体包截断或无效",e);}
    }
    public String kind(){return image?"image":frames.isEmpty()?"audio":"video";}
    public int frameCount(){return frames.size();}
    public byte[] frame(int index){var f=frames.get(index);return Arrays.copyOfRange(bytes,f.offset(),f.offset()+f.length());}
    public InputStream audio(){return new ByteArrayInputStream(bytes,audioOffset,audioLength);}
}

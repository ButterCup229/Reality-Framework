package com.reality.common.creator.assets;

import com.google.gson.*;
import com.reality.core.creator.appearance.TextureAnimation;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/** Private, bounded ancillary PNG chunk. The content hash binds pixels AND frame timing. */
public final class TextureAnimationPng {
    private static final int TAG=0x7266416e; // rfAn
    public static byte[] attach(byte[] png,TextureAnimation animation){
        if(animation==null)return png;
        byte[] json=new Gson().toJson(animation).getBytes(StandardCharsets.UTF_8);
        var out=ByteBuffer.allocate(png.length+json.length+12);out.put(png,0,png.length-12).putInt(json.length).putInt(TAG).put(json);
        var crc=new CRC32();crc.update(out.array(),out.position()-json.length-4,json.length+4);out.putInt((int)crc.getValue()).put(png,png.length-12,12);
        if(out.capacity()>AssetPayloads.MAX_OUTPUT_BYTES)throw new IllegalArgumentException("动画贴图容量超限");return out.array();
    }
    public static TextureAnimation read(byte[] png,int width,int height){
        TextureAnimation result=null;var data=ByteBuffer.wrap(png);
        if(png.length<8)throw new IllegalArgumentException("PNG 不完整");data.position(8);
        while(data.remaining()>=12){int length=data.getInt(),tag=data.getInt();if(length<0||length>data.remaining()-4)throw new IllegalArgumentException("PNG 分块无效");int offset=data.position();
            if(tag==TAG){
                if(result!=null||length>2048)throw new IllegalArgumentException("动画元数据重复或超限");
                var crc=new CRC32();crc.update(png,offset-4,length+4);if((int)crc.getValue()!=data.getInt(offset+length))throw new IllegalArgumentException("动画元数据校验失败");
                result=new Gson().fromJson(new String(png,offset,length,StandardCharsets.UTF_8),TextureAnimation.class);
                if(result==null)throw new IllegalArgumentException("动画元数据为空");result.validateSheet(width,height);
            }
            data.position(offset+length+4);
        }
        return result;
    }
    public static byte[] metadata(TextureAnimation animation){
        var a=new JsonObject();a.addProperty("width",animation.frameWidth());a.addProperty("height",animation.frameHeight());
        var frames=new JsonArray();for(int i=0;i<animation.ticks().size();i++){var frame=new JsonObject();frame.addProperty("index",i);frame.addProperty("time",animation.ticks().get(i));frames.add(frame);}a.add("frames",frames);var root=new JsonObject();root.add("animation",a);return root.toString().getBytes(StandardCharsets.UTF_8);
    }
    private TextureAnimationPng(){}
}

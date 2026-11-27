package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import java.io.*;
import net.minecraft.core.SectionPos;

/** A BLOCK-only layer of independently anchored 16-cubes. A face starts on its
 * actual card boundary. Terminal tiles overlap when a face is not a multiple of
 * sixteen. Lookup clips their union to the owned box and the native storage slot. */
public record BlockLightShell(int x0,int y0,int z0,int x1,int y1,int z1) {
    public static final int TILE=16;
    // Local priority over the prepared BLOCK values of the same card.
    private static final int REALTIME_BEFORE_PREPARED=1;
    public BlockLightShell{
        if(x0>x1||y0>y1||z0>z1)throw new IllegalArgumentException("Inverted BLOCK bounds");
    }
    public static BlockLightShell of(BuildingScene.Box box){
        var a=box.min();var b=box.max();
        return new BlockLightShell(a.x(),a.y(),a.z(),b.x(),b.y(),b.z());
    }
    public BlockLightMask inside(SectionPos at){return box(at,0);}
    public BlockLightMask core(SectionPos at){return box(at,-TILE);}
    public BlockLightMask realtime(SectionPos at){return inside(at).minus(core(at));}
    /** Active live BLOCK markers win even if a different card has a higher structural priority. */
    public BlockLightMask allowPrepared(SectionPos at,BlockLightMask offered){return offered.minus(realtime(at));}
    public BlockLightMask withOuterRing(SectionPos at){return box(at,TILE);}
    private BlockLightMask box(SectionPos at,int margin){
        return BlockLightMask.box(at,x0-margin,y0-margin,z0-margin,x1+margin,y1+margin,z1+margin);
    }
    void write(DataOutput out)throws IOException{
        out.writeByte(TILE);out.writeByte(REALTIME_BEFORE_PREPARED);
        out.writeInt(x0);out.writeInt(y0);out.writeInt(z0);out.writeInt(x1);out.writeInt(y1);out.writeInt(z1);
    }
    static BlockLightShell read(DataInput in)throws IOException{
        if(in.readUnsignedByte()!=TILE||in.readUnsignedByte()!=REALTIME_BEFORE_PREPARED)
            throw new IOException("Unknown BLOCK boundary layer");
        try{return new BlockLightShell(in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt());}
        catch(IllegalArgumentException ex){throw new IOException("Invalid BLOCK boundary layer",ex);}
    }
}

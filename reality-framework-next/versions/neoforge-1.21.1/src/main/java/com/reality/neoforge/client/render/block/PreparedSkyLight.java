package com.reality.neoforge.client.render.block;

import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;

/** Seeds direct skylight on a fresh RF-owned engine from the current vertical
 * entrances. The native engine handles lateral propagation, optical shapes and publication. */
public final class PreparedSkyLight {
    public interface Inputs extends LightChunkGetter {}
    public interface Probe extends Inputs { void recordSkyStorage(boolean publish,long nanos); }
    public interface Access {
        boolean reality$ownsSkyInputs(Inputs inputs);
        void reality$enableSkyColumn(long column);
        DataLayer reality$writableSkyLayer(long section);
        void reality$queueSkySource(long position,long directions);
    }
    public static final class Counts {
        public long columns,allocatedSections,uniformSections,partialSections,directCells,propagationSources,skippedSeedSlots;
    }
    private final Inputs inputs;
    private final Access nativeSky;
    private final int low,high;
    private final Counts counts;
    private final int[] heights=new int[18*18],rowMin=new int[16],rowMax=new int[16];
    static final boolean TRIAL=Boolean.getBoolean("reality.outerGodBenchmark")&&"1".equals(System.getenv("RF_SKY_ROW_TRIAL"));
    public static PreparedSkyLight attach(Inputs inputs,LayerLightEventListener listener,int low,int high,Counts counts){
        return listener instanceof Access access&&access.reality$ownsSkyInputs(inputs)?new PreparedSkyLight(inputs,access,low,high,counts):null;
    }
    private PreparedSkyLight(Inputs inputs,Access nativeSky,int low,int high,Counts counts){
        this.inputs=inputs;this.nativeSky=nativeSky;this.low=low;this.high=high;this.counts=counts;
    }
    private ChunkSkyLightSources column(int x,int z){
        LightChunk chunk=inputs.getChunkForLighting(x,z);return chunk==null?null:chunk.getSkyLightSources();
    }
    private static int entrance(ChunkSkyLightSources source,int x,int z){
        return source==null?Integer.MIN_VALUE:source.getLowestSourceY(x,z);
    }

    public void seed(ChunkPos cp){seed(cp,null);}
    public void seed(ChunkPos cp,java.util.BitSet required){
        var center=column(cp.x,cp.z);var north=column(cp.x,cp.z-1);var south=column(cp.x,cp.z+1);
        var west=column(cp.x-1,cp.z);var east=column(cp.x+1,cp.z);
        int highest=Integer.MIN_VALUE,lowest=Integer.MAX_VALUE;
        for(int a=0;a<16;a++){
            int n=entrance(north,a,15),s=entrance(south,a,0),w=entrance(west,15,a),e=entrance(east,0,a);
            heights[a+1]=n;heights[17*18+a+1]=s;heights[(a+1)*18]=w;heights[(a+1)*18+17]=e;
            highest=Math.max(highest,Math.max(Math.max(n,s),Math.max(w,e)));
            int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;
            for(int x=0;x<16;x++){
                int v=entrance(center,x,a);heights[(a+1)*18+x+1]=v;min=Math.min(min,v);max=Math.max(max,v);
            }
            rowMin[a]=min;rowMax[a]=max;lowest=Math.min(lowest,min);highest=Math.max(highest,max);
        }
        nativeSky.reality$enableSkyColumn(SectionPos.getZeroNode(cp.x,cp.z));
        if(counts!=null)counts.columns++;
        for(int sy=high-1;sy>=low;sy--){
            int y0=sy<<4,y1=y0+15;if(lowest>y1)break;
            if(required!=null&&!required.get(sy-low)){if(counts!=null)counts.skippedSeedSlots++;continue;}
            var layer=nativeSky.reality$writableSkyLayer(SectionPos.asLong(cp.x,sy,cp.z));if(layer==null)continue;
            if(counts!=null)counts.allocatedSections++;
            if(highest<y0){
                // All 256 rays and all edge neighbors are direct sources down past this slab.
                layer.fill(15);if(counts!=null){counts.uniformSections++;counts.directCells+=4096;}continue;
            }
            if(counts!=null)counts.partialSections++;
            fillDirect(layer,y0);
            submitInterfaces(cp,y0,y1);
        }
    }
    private void fillDirect(DataLayer layer,int y0){
        byte[] plane=null;
        for(int y=0;y<16;y++)for(int z=0;z<16;z++){
            int worldY=y0+y;if(worldY<rowMin[z])continue;
            if(plane==null)plane=layer.getData();
            int base=(y<<7)|(z<<3);
            if(worldY>=rowMax[z]){
                Arrays.fill(plane,base,base+8,(byte)255);if(counts!=null)counts.directCells+=16;
            }else{
                int h=(z+1)*18+1;
                for(int x=0;x<16;x++)if(worldY>=heights[h+x]){
                    plane[base+(x>>>1)]|=(byte)(15<<((x&1)*4));if(counts!=null)counts.directCells++;
                }
            }
        }
    }
    private void submitInterfaces(ChunkPos cp,int y0,int y1){
        for(int z=0;z<16;z++)for(int x=0;x<16;x++){
            int i=(z+1)*18+x+1;
            int h=heights[i],n=heights[i-18],s=heights[i+18],w=heights[i-1],e=heights[i+1];
            int adjacent=Math.max(Math.max(n,s),Math.max(w,e));
            // The min-value sentinel means open sky through the world bottom.
            long last=Math.max((long)h,(long)adjacent-1);
            int end=(int)Math.min(y1,last);
            for(int y=Math.max(y0,h);y<=end;y++){
                long directions=LightEngine.QueueEntry.increaseSkySourceInDirections(y==h,y<n,y<s,y<w,y<e);
                nativeSky.reality$queueSkySource(BlockPos.asLong(cp.getMinBlockX()+x,y,cp.getMinBlockZ()+z),directions);
                if(counts!=null)counts.propagationSources++;
            }
        }
    }
}

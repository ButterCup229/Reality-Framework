package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingLayerCompiler.Compiled;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.extensions.IBlockExtension;

import java.io.*;
import java.util.*;

/** Block light for a complete authored section, valid with a non-emitting halo.
 * Comparing opaque and clear exteriors also covers light that exits and re-enters a section. */
public final class BuildingLocalLight {
    private BuildingLocalLight(){}
    private static final int EDGE=18, PLANE=EDGE*EDGE, SIZE=PLANE*EDGE;
    private static final int[] STEP={1,-1,EDGE,-EDGE,PLANE,-PLANE};
    private record Optics(int emission,int loss){}
    static final class Cooker {
        private final Map<String,Optics> optics=new HashMap<>();
        byte[] cook(Compiled section)throws IOException{
            int low=15,high=0;
            for(String name:section.palette()){
                var value=optics.computeIfAbsent(name,BuildingLocalLight::optics);
                if(value.emission<0)return null;
                low=Math.min(low,value.emission);high=Math.max(high,value.emission);
            }
            if(low==high)return new byte[]{(byte)low};
            for(String name:section.palette())if(optics.get(name).loss<0)return null;
            var blob=BuildingCacheBlob.decode(section.contents().getFirst().bytes());
            if(blob.cellCount()!=4096)return null;
            var palette=blob.palette().stream().map(optics::get).toList();
            byte[] loss=new byte[SIZE],seeds=new byte[SIZE];
            Arrays.fill(loss,(byte)15);
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                var value=palette.get(blob.paletteIndex((x<<8)|(z<<4)|y)-1);
                int i=at(x,y,z);loss[i]=(byte)value.loss;seeds[i]=(byte)value.emission;
            }
            var closed=solve(loss,seeds);
            boolean reachesEdge=false;
            for(int i=0;i<SIZE;i++)if(border(i)){
                loss[i]=1;
                if(!reachesEdge)for(int step:STEP){
                    int j=i+step;
                    if(j>=0 && j<SIZE && !border(j) && closed[j]>1){reachesEdge=true;break;}
                }
            }
            var open=reachesEdge?solve(loss,seeds):closed;
            var result=new byte[2048];
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                int i=at(x,y,z);if(open[i]!=closed[i])return null;
                int n=(y<<8)|(z<<4)|x;
                result[n>>1]|=(byte)(closed[i]<<((n&1)*4));
            }
            return result;
        }
    }
    private static int at(int x,int y,int z){return (x+1)+(z+1)*EDGE+(y+1)*PLANE;}
    private static boolean border(int i){
        int x=i%EDGE,z=i/EDGE%EDGE,y=i/PLANE;
        return x==0||x==17||y==0||y==17||z==0||z==17;
    }
    private static byte[] solve(byte[] loss,byte[] seeds){
        byte[] light=seeds.clone();
        var queue=new IntArrayFIFOQueue();
        for(int i=0;i<SIZE;i++)if(light[i]>1)queue.enqueue(i);
        while(!queue.isEmpty()){
            int i=queue.dequeueInt(),v=light[i],x=i%EDGE,z=i/EDGE%EDGE,y=i/PLANE;
            for(int d=0;d<6;d++){
                if(d==0&&x==17||d==1&&x==0||d==2&&z==17||d==3&&z==0||d==4&&y==17||d==5&&y==0)continue;
                int j=i+STEP[d],next=v-loss[j];if(next<=light[j])continue;
                light[j]=(byte)next;if(next>1)queue.enqueue(j);
            }
        }
        return light;
    }
    private static final Optics UNKNOWN=new Optics(-1,-1);
    private static Optics optics(String name){
        if(!name.startsWith("minecraft:"))return UNKNOWN;
        try{
            var state=BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(),name,false).blockState();
            var block=state.getBlock();var type=block.getClass();
            if(!type.getPackageName().equals("net.minecraft.world.level.block")||block.hasDynamicShape()||state.hasBlockEntity()
                    ||state.hasDynamicLightEmission()||type.getMethod("getLightEmission",BlockState.class,BlockGetter.class,BlockPos.class).getDeclaringClass()!=IBlockExtension.class)return UNKNOWN;
            return new Optics(state.getLightEmission(),state.canOcclude()&&state.useShapeForLightOcclusion()?-1:
                    Math.max(1,state.getLightBlock(EmptyBlockGetter.INSTANCE,BlockPos.ZERO)));
        }catch(com.mojang.brigadier.exceptions.CommandSyntaxException|ReflectiveOperationException invalid){return UNKNOWN;}
    }
}

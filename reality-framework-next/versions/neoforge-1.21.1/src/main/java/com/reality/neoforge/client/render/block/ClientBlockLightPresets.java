package com.reality.neoforge.client.render.block;

import com.reality.neoforge.client.buildingcache.ClientBuildingCache.StaticLightInput;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.DataLayer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-world cache of verified BLOCK results. A complete 16-block halo is wider
 * than the range of any vanilla block emitter. Only full static inputs qualify. */
final class ClientBlockLightPresets {
    interface Inputs { StaticLightInput at(int x,int y,int z); }
    record Key(long section,List<StaticLightInput> neighborhood){}
    record Proof(int uniform,Key key){
        boolean allowsImportedLayer(){
            if(key==null)return false;
            // The native receipts cover a complete 16-block halo. Index 13 is the center.
            for(int i=0;i<27;i++)if(i!=13 && key.neighborhood().get(i).maximumEmission()!=0)return false;
            return true;
        }
    }
    private static final int CAPACITY=4096;
    private final Map<Key,DataLayer> frames=new LinkedHashMap<>(64,.75f,true);

    static Proof prove(Inputs inputs,int x,int y,int z){
        var center=inputs.at(x,y,z);
        if(center==null)return null;
        boolean uniform=center.minimumEmission()==center.maximumEmission();
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++){
            var input=inputs.at(x+dx,y+dy,z+dz);
            if(input==null)return null;
            if(input.maximumEmission()>center.minimumEmission())uniform=false;
        }
        if(uniform)return new Proof(center.minimumEmission(),null);
        var halo=new StaticLightInput[27];
        int i=0;
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)
            halo[i++]=inputs.at(x+dx,y+dy,z+dz);
        return new Proof(-1,new Key(SectionPos.asLong(x,y,z),List.copyOf(Arrays.asList(halo))));
    }

    synchronized DataLayer read(Key key){return frames.get(key);}
    synchronized void accept(Map<Key,DataLayer> learned){
        frames.putAll(learned);
        while(frames.size()>CAPACITY)frames.remove(frames.keySet().iterator().next());
    }
}

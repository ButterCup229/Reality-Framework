package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.DataLayer;

/** Compare every proposed output slot with a fresh vanilla engine built from the
 * live blocks. The input halo belongs to neighboring jobs and is never published here. */
public final class SpatialLightOracleSmoke {
    static final boolean ENABLED=Boolean.getBoolean("reality.outerGodBenchmark")
            && "1".equals(System.getenv("RF_REGION_LIGHT_ORACLE"));
    static long jobs,slots,nibbles,topology;
    static String first="";
    public static void start(){
        jobs=slots=nibbles=topology=0;first="";
        SpatialBuildingLight.isolatedComparison(ENABLED?SpatialLightOracleSmoke::compare:null);
    }
    public record Diagnostics(long jobs,long slots,long differentNibbles,long differentTopology,String firstDifference){}
    public static Diagnostics diagnostics(){return new Diagnostics(jobs,slots,nibbles,topology,first);}

    static void compare(ClientLevel level,BuildingLightVolume frozen,BuildingLightRegion inputs,
                        it.unimi.dsi.fastutil.longs.LongOpenHashSet output,BuildingLightVolume.Result result){
        var reference=com.reality.neoforge.creator.building.OuterGodIndependentLightSmoke.fromCurrentBlocks(level,frozen.columns.keySet());
        var engine=reference.engine();
        if(reference.entranceDifferences()!=0)throw new AssertionError("Live sky entrances differ from final blocks");
        var updates=java.util.List.of(new Long2ObjectOpenHashMap<DataLayer>(),new Long2ObjectOpenHashMap<DataLayer>());
        for(var change:result.changes)updates.get(change.layer()).put(change.at().asLong(),change.value());
        jobs++;
        for(var row:frozen.columns.long2ObjectEntrySet()){
            if(!output.contains(row.getLongKey()))continue;
            var cp=new ChunkPos(row.getLongKey());var col=row.getValue();
            for(int c=0;c<frozen.channels;c++)for(int i=0;i<frozen.count;i++){
                var at=SectionPos.of(cp,frozen.low+i);
                var expected=engine.getLayerListener(BuildingLightVolume.LAYERS[c]).getDataLayerData(at);
                var predicted=updates.get(c).getOrDefault(at.asLong(),col.old[c][i]);
                slots++;
                if(BuildingLightVolume.equal(predicted,expected))continue;
                if(first.isEmpty())first=BuildingLightVolume.LAYERS[c]+" "+at+" tileInput="+inputs.columns.contains(row.getLongKey())
                        +" output="+inputs.output().contains(row.getLongKey())+" changed="+updates.get(c).containsKey(at.asLong());
                if(predicted==null||expected==null){topology++;continue;}
                for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)
                    if(predicted.get(x,y,z)!=expected.get(x,y,z))nibbles++;
            }
        }
    }
    private SpatialLightOracleSmoke(){}
}

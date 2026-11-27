package com.reality.neoforge.creator.building;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.*;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;

/** Seeds a private native block-light calculation. The caller has already proved
 * complete ownership and current geometry of every seed and its one-section halo. */
public final class PreparedBlockLightPropagation {
    private PreparedBlockLightPropagation() {}

    /** Publishes the verified nibbles into an initialized BLOCK store. No light
     * sources are submitted and no seam checks are enqueued by this operation. */
    public static int install(LevelLightEngine engine,Long2ObjectMap<DataLayer> sections){
        if(sections.isEmpty())return 0;
        var block=engine.getLayerListener(LightLayer.BLOCK);
        int installed=0;
        for(var row:sections.long2ObjectEntrySet()){
            var at=SectionPos.of(row.getLongKey());
            if(block.getDataLayerData(at)!=null){
                engine.queueSectionData(LightLayer.BLOCK,at,row.getValue().copy());
                installed++;
            }
        }
        if(installed>0)block.runLightUpdates();
        return installed;
    }

    /** Only ready-to-live boundaries transmit light. Two installed neighbors
     * already contain each other's contribution. */
    public static int checkInterfaces(LevelLightEngine engine,Long2ObjectMap<DataLayer> sections){
        return checkInterfaces(engine,sections,it.unimi.dsi.fastutil.longs.Long2ObjectMaps.emptyMap());
    }
    private static int checkInterfaces(LevelLightEngine engine,Long2ObjectMap<DataLayer> sections,Long2ObjectMap<BlockLightMask> partial){
        if(sections.isEmpty())return 0;
        var block=engine.getLayerListener(LightLayer.BLOCK);
        var pos=new BlockPos.MutableBlockPos();int checks=0;
        for(var row:sections.long2ObjectEntrySet()){
            var at=SectionPos.of(row.getLongKey());var light=row.getValue();
            if(light.isDefinitelyHomogenous()&&light.get(0,0,0)<=1)continue;
            for(var direction:Direction.values()){
                long neighbor=SectionPos.asLong(at.x()+direction.getStepX(),at.y()+direction.getStepY(),at.z()+direction.getStepZ());
                if(sections.containsKey(neighbor))continue;
                var mask=partial.get(neighbor);
                for(int u=0;u<16;u++)for(int v=0;v<16;v++){
                    int edge=direction.getAxisDirection()==Direction.AxisDirection.POSITIVE?15:0;
                    int x=direction.getAxis()==Direction.Axis.X?edge:u;
                    int y=direction.getAxis()==Direction.Axis.Y?edge:direction.getAxis()==Direction.Axis.X?u:v;
                    int z=direction.getAxis()==Direction.Axis.Z?edge:v;
                    if(light.get(x,y,z)<=1)continue;
                    pos.set(at.minBlockX()+x+direction.getStepX(),at.minBlockY()+y+direction.getStepY(),at.minBlockZ()+z+direction.getStepZ());
                    if(mask!=null&&mask.includes(((pos.getY()&15)<<8)|((pos.getZ()&15)<<4)|(pos.getX()&15)))continue;
                    block.checkBlock(pos);checks++;
                }
            }
        }
        return checks;
    }
    /** A fresh private engine only needs immutable light where it can flow
     * into a live section. The owner publishes all verified interiors directly. */
    public static int seedForLiveNeighbors(LevelLightEngine engine,Long2ObjectMap<DataLayer> sections){
        return seedForLiveNeighbors(engine,sections,it.unimi.dsi.fastutil.longs.Long2ObjectMaps.emptyMap(),it.unimi.dsi.fastutil.longs.Long2ObjectMaps.emptyMap());
    }

    /** Mixed slots have more interfaces inside the native 16-cube. Only live cells
     * across a lit interface need a native check. Static emitters are not enumerated. */
    public static int seedForLiveNeighbors(LevelLightEngine engine,Long2ObjectMap<DataLayer> sections,
            Long2ObjectMap<BlockLightMask> masks,Long2ObjectMap<DataLayer> mixed){
        var boundary=new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<DataLayer>();
        for(var row:sections.long2ObjectEntrySet()){
            var light=row.getValue();
            if(light.isDefinitelyHomogenous()&&light.get(0,0,0)==0)continue;
            var at=SectionPos.of(row.getLongKey());
            for(var d:Direction.values()){
                long neighbor=SectionPos.asLong(at.x()+d.getStepX(),at.y()+d.getStepY(),at.z()+d.getStepZ());
                if(!sections.containsKey(neighbor)){boundary.put(row.getLongKey(),light);break;}
            }
        }
        var checks=new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        var dark=new DataLayer();
        for(var entry:masks.long2ObjectEntrySet()){
            var s=SectionPos.of(entry.getLongKey());var light=mixed.get(entry.getLongKey());var mask=entry.getValue();
            if(light.isDefinitelyHomogenous()&&light.get(0,0,0)<=1)continue;
            // Even when another face already scheduled a given target, the native
            // update still needs this face's light as an input.
            boolean[] supplies={false};
            mask.interfaces((i,dir)->{
                int x=i&15,y=i>>>8,z=(i>>>4)&15;
                if(light.get(x,y,z)<=1)return;
                int wx=s.minBlockX()+x+dir.getStepX(),wy=s.minBlockY()+y+dir.getStepY(),wz=s.minBlockZ()+z+dir.getStepZ();
                long neighbor=SectionPos.asLong(wx>>4,wy>>4,wz>>4);
                if(neighbor!=s.asLong()){
                    if(sections.containsKey(neighbor))return;
                    var other=masks.get(neighbor);
                    if(other!=null&&other.includes(((wy&15)<<8)|((wz&15)<<4)|(wx&15)))return;
                }
                supplies[0]=true;
                checks.add(BlockPos.asLong(wx,wy,wz));
            });
            if(supplies[0])boundary.put(entry.getLongKey(),mask.apply(dark,light));
        }
        install(engine,boundary);
        int submitted=checkInterfaces(engine,sections,masks);
        var listener=engine.getLayerListener(LightLayer.BLOCK);var pos=new BlockPos.MutableBlockPos();
        for(var it=checks.iterator();it.hasNext();)listener.checkBlock(pos.set(it.nextLong()));
        return submitted+checks.size();
    }
}

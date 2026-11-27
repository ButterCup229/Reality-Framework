package com.reality.neoforge.creator.building;

import net.minecraft.core.SectionPos;
import java.util.function.Predicate;
import java.util.function.Function;
import com.reality.common.creator.building.BuildingScene;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/** RF block-light section classification. All predicates take section coordinates.
 * A hole or partially owned section breaks the interior on every touching side. */
final class BuildingBlockLightLayout {
    private BuildingBlockLightLayout() {}

    static boolean interior(SectionPos center,Predicate<SectionPos> fullyOwned){
        for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++)
            if(!fullyOwned.test(SectionPos.of(center.x()+x,center.y()+y,center.z()+z)))return false;
        return true;
    }

    /** Construct the actual higher-card exclusion once per switch. Sparse rows
     * use their clipped occupied extent, so a lone cell need not claim a native slot. */
    static Function<SectionPos,BlockLightMask> higherRing(BuildingScene.Recording recording,String card){
        if(card==null)return s->BlockLightMask.NONE;
        var box=recording.config().boxFor(card);
        if(recording.config().emptyCard(card))return BlockLightShell.of(box)::withOuterRing;
        var excluded=new Long2ObjectOpenHashMap<BlockLightMask>();
        recording.cardProjectionSlices(card,java.util.List.of()).forEach((key,projection)->{
            var p=BuildingScene.Pos.parse(key);
            int ox=p.x()<<4,oy=p.y()<<4,oz=p.z()<<4;
            int x0=16,y0=16,z0=16,x1=-1,y1=-1,z1=-1;
            var mask=projection.positionMask();
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1)){
                int x=i>>>8,y=i&15,z=(i>>>4)&15;
                if(ox+x<box.min().x()||ox+x>box.max().x()||oy+y<box.min().y()||oy+y>box.max().y()||oz+z<box.min().z()||oz+z>box.max().z())continue;
                x0=Math.min(x0,x);y0=Math.min(y0,y);z0=Math.min(z0,z);
                x1=Math.max(x1,x);y1=Math.max(y1,y);z1=Math.max(z1,z);
            }
            if(x1<0)return;
            var occupied=new BlockLightShell(ox+x0,oy+y0,oz+z0,ox+x1,oy+y1,oz+z1);
            for(int x=p.x()-1;x<=p.x()+1;x++)for(int y=p.y()-1;y<=p.y()+1;y++)for(int z=p.z()-1;z<=p.z()+1;z++){
                var dest=SectionPos.of(x,y,z);var band=occupied.withOuterRing(dest);
                if(band!=BlockLightMask.NONE)excluded.merge(dest.asLong(),band,BlockLightMask::union);
            }
        });
        return at->excluded.getOrDefault(at.asLong(),BlockLightMask.NONE);
    }

    /** Even a partially covered section is an actual origin of the high-card seam. */
    static boolean touchesOverlay(SectionPos center,Predicate<SectionPos> highCoverage){
        return !interior(center,section->!highCoverage.test(section));
    }
}

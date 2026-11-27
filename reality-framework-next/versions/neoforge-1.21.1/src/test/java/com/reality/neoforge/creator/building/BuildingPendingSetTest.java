package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingPendingSetTest {
    @Test void skyFrontierKeepsNearbyColumnsFirstThenUpperLayersAndExplicitEdits(){
        var near=net.minecraft.core.SectionPos.of(0,2,0);
        var farLow=net.minecraft.core.SectionPos.of(7,2,0);
        var farHigh=net.minecraft.core.SectionPos.of(7,12,0);
        var fartherHigh=net.minecraft.core.SectionPos.of(9,12,0);
        var pending=new BuildingPendingSet();
        for(var s:List.of(farLow,fartherHigh,near,farHigh))pending.addSection(s);
        pending.prioritize(new BlockPos(8,40,8),BuildingPendingSet.Order.SKY_FRONTIER);
        assertEquals(List.of(near,farHigh,fartherHigh,farLow),pending.leadingSections(10));
        var changed=new BuildingPendingSet();changed.add(farLow.origin());
        pending.prioritizeChanges(changed,near.origin());pending.prioritize(near.origin(),BuildingPendingSet.Order.SKY_FRONTIER);
        assertEquals(farLow,pending.firstSection());
        assertEquals(16384,pending.size());
    }
    @Test void columnOrderingGroupsTopDownAndKeepsExplicitEditsAhead(){
        var nearLow=net.minecraft.core.SectionPos.of(-1,1,-1);
        var nearHigh=net.minecraft.core.SectionPos.of(-1,14,-1);
        var farLow=net.minecraft.core.SectionPos.of(8,1,2);
        var farHigh=net.minecraft.core.SectionPos.of(8,14,2);
        var pending=new BuildingPendingSet();
        for(var s:List.of(farLow,nearLow,farHigh,nearHigh))pending.addSection(s);
        var otherViewer=new BuildingPendingSet();otherViewer.addAll(pending);
        pending.prioritize(new BlockPos(-8,24,-8),true);
        assertEquals(List.of(nearHigh,nearLow,farHigh,farLow),pending.leadingSections(10));
        var edit=new BuildingPendingSet();edit.add(farLow.origin());
        pending.prioritizeChanges(edit,nearLow.origin());pending.prioritize(nearLow.origin(),true);
        assertEquals(farLow,pending.firstSection());
        assertEquals(4*4096,pending.size());assertEquals(4*4096,otherViewer.size());
        assertEquals(farLow,otherViewer.firstSection(),"sort never rearranges another viewer");
        pending.removeChunk(8,2);pending.prioritize(nearLow.origin(),false);
        assertEquals(nearLow,pending.firstSection(),"ordinary order remains nearest in 3D");
    }
    @Test void explicitPastePrecedesNearbyBackgroundAndKeepsPriorityWhileMoving(){
        var near=net.minecraft.core.SectionPos.of(0,4,0);
        var far=net.minecraft.core.SectionPos.of(24,4,0);
        var background=new BuildingPendingSet();
        background.addSection(near);
        background.addSection(far);
        var editor=new BuildingPendingSet();editor.addAll(background);
        var otherViewer=new BuildingPendingSet();otherViewer.addAll(background);
        var paste=new BuildingPendingSet();paste.add(far.origin());

        editor.prioritizeChanges(paste,near.origin());
        assertEquals(far,editor.firstSection());
        editor.pollFirst();
        editor.addSection(net.minecraft.core.SectionPos.of(1,4,0));
        editor.prioritize(near.origin());
        assertEquals(far,editor.firstSection());
        otherViewer.prioritize(near.origin());
        assertEquals(near,otherViewer.firstSection());
        assertEquals(8192,background.size());
        assertEquals(1,paste.size());

        editor.removeSection(far);
        editor.addSection(far);
        editor.prioritize(near.origin());
        assertEquals(near,editor.firstSection());
        editor.prioritizeChanges(paste,near.origin());
        editor.removeChunk(far.x(),far.z());
        editor.addSection(far);
        editor.prioritize(near.origin());
        assertEquals(near,editor.firstSection());
        editor.prioritizeChanges(paste,near.origin());
        editor.clear();
        editor.addAll(background);
        editor.prioritize(near.origin());
        assertEquals(near,editor.firstSection());
    }

    @Test void consumingAllPreferredCellsReleasesPreferenceBeforeLaterUpdates(){
        var near=new BlockPos(0,64,0);var far=new BlockPos(384,64,0);
        var changes=new BuildingPendingSet();changes.add(far);
        var pending=new BuildingPendingSet();pending.add(near);pending.add(far);
        pending.prioritizeChanges(changes,near);
        assertEquals(far,pending.pollFirst());
        pending.add(far);pending.prioritize(near);
        assertEquals(near,pending.pollFirst());
        assertEquals(far,pending.pollFirst());
        assertTrue(pending.isEmpty());
    }

    @Test void sectionMaskMergeOwnsInputAndPreservesSharedCopies(){
        var section=net.minecraft.core.SectionPos.of(-2,4,-3);
        var bits=new BitSet(4096);bits.set(1);bits.set(17);bits.set(4095);
        var pending=new BuildingPendingSet();pending.addSectionMask(section,bits);bits.clear();
        assertEquals(3,pending.size());assertTrue(pending.contains(section.relativeToBlockPos((short)17)));
        var other=new BuildingPendingSet();other.addAll(pending);
        bits.set(18);pending.addSectionMask(section,bits);bits.clear();
        assertEquals(4,pending.size());assertEquals(3,other.size());
        assertFalse(other.contains(section.relativeToBlockPos((short)18)));
        bits.set(4096);assertThrows(IllegalArgumentException.class,()->pending.addSectionMask(section,bits));
        assertEquals(4,pending.size());pending.removeChunk(-2,-3);assertTrue(pending.isEmpty());assertEquals(3,other.size());
    }

    @Test void pollAndWatchedMergeDoNotCopyOrDrainOtherViewers(){
        var source=new BuildingPendingSet();for(int x=0;x<2000;x++)source.addSection(net.minecraft.core.SectionPos.of(x,0,0));
        var viewer=new BuildingPendingSet();viewer.addChunks(source,Set.of(net.minecraft.world.level.ChunkPos.asLong(5,0)));
        assertEquals(4096,viewer.size());var copy=new BuildingPendingSet();copy.addAll(viewer);
        for(int i=0;i<4096;i++){var p=viewer.pollFirst();assertEquals(5,p.getX()>>4);assertTrue(copy.contains(p));}
        assertNull(viewer.pollFirst());assertEquals(4096,copy.size());assertEquals(2000*4096,source.size());
        viewer.addChunks(source,Set.of(net.minecraft.world.level.ChunkPos.asLong(5,0)));assertEquals(4096,viewer.size());
    }
    @Test void fullSectionCorrectionPreservesCopyOnWriteAndChunkIndex(){
        var set=new BuildingPendingSet();var section=net.minecraft.core.SectionPos.of(-2,3,4);set.addSection(section);set.addSection(section);assertEquals(4096,set.size());
        var copy=new BuildingPendingSet();copy.addAll(set);var first=set.iterator().next();set.remove(first);assertEquals(4096,copy.size());assertTrue(copy.contains(first));set.addSection(section);assertEquals(4096,set.size());
        set.removeChunk(-2,4);assertTrue(set.isEmpty());assertEquals(4096,copy.size());
    }
    @Test void chunkIndexStaysCorrectThroughEveryRemovalAndReinsertionPath() {
        var pending=new BuildingPendingSet();var expected=new HashSet<BlockPos>();var random=new Random(88);
        for(int n=0;n<5000;n++) {
            var pos=new BlockPos(random.nextInt(96)-48,random.nextInt(96)-48,random.nextInt(96)-48);
            switch(n%6) {
                case 0,1 -> {assertEquals(expected.add(pos),pending.add(pos));}
                case 2 -> {assertEquals(expected.remove(pos),pending.remove(pos));}
                case 3 -> {int x=pos.getX()>>4,z=pos.getZ()>>4;pending.removeChunk(x,z);expected.removeIf(p->(p.getX()>>4)==x&&(p.getZ()>>4)==z);}
                case 4 -> {var more=new BuildingPendingSet();more.add(pos);pending.addAll(more);expected.add(pos);more.removeChunk(pos.getX()>>4,pos.getZ()>>4);}
                default -> {if(!pending.isEmpty()){var it=pending.iterator();var removed=it.next();it.remove();expected.remove(removed);}}
            }
            assertEquals(expected.size(),pending.size());assertEquals(expected,new HashSet<>(pending));
            if(n%100==99){pending.clear();expected.clear();}
        }
    }
    @Test void fiveDenseCardsUnloadingDistantChunksNeverEnumeratesPendingBlocks() {
        var masks=new BuildingPendingSet();var oldQueue=new LinkedHashSet<BlockPos>();
        // Five independent 64 x 48 x 64 cards, roughly one million pending relights.
        for(int card=0;card<5;card++)for(int x=0;x<64;x++)for(int z=0;z<64;z++)for(int y=0;y<48;y++){
            var pos=new BlockPos(card*80+x,y,z);masks.add(pos);oldQueue.add(pos);
        }
        int count=masks.size();assertEquals(983040,count);
        long oldStart=System.nanoTime();
        // Camera movement unloads distant columns; even no-match removals scanned the ENTIRE old queue.
        for(int repeat=0;repeat<40;repeat++){final int x=100+repeat;oldQueue.removeIf(p->(p.getX()>>4)==x&&(p.getZ()>>4)==100);}
        long oldNs=System.nanoTime()-oldStart,newStart=System.nanoTime();
        for(int repeat=0;repeat<40;repeat++)masks.removeChunk(100+repeat,100);
        long newNs=System.nanoTime()-newStart;
        assertEquals(count,masks.size());assertEquals(count,oldQueue.size());
        // Occupied column removal, repeat no-op, then re-entry; source masks remain intact.
        var pending=new BuildingPendingSet();pending.addAll(masks);pending.removeChunk(0,0);pending.removeChunk(0,0);
        assertEquals(count-12288,pending.size());assertEquals(count,masks.size());pending.addAll(masks);assertEquals(count,pending.size());
        System.out.println("BUILDING_FIVE_CARD_UNLOAD cells="+count+" columns=40 old_ms="+oldNs/1e6+" indexed_ms="+newNs/1e6+"; microbenchmark only, not frame time");
    }
    @Test void chunkMasksAreSharedButConsumptionAndUnloadingNeverMutateTheIndex() {
        var index=new BuildingPendingSet();
        for(int x=-16;x<16;x++)for(int z=-16;z<16;z++)for(int y=-16;y<32;y++)index.add(new BlockPos(x,y,z));
        var pending=new BuildingPendingSet();pending.addAll(index);pending.addAll(index);
        assertEquals(49152,pending.size());
        var it=pending.iterator();for(int n=0;n<64;n++){it.next();it.remove();}
        assertEquals(49152-64,pending.size());assertEquals(49152,index.size());
        pending.addAll(index);assertEquals(49152,pending.size());
        pending.removeChunk(-1,-1);assertEquals(36864,pending.size());assertEquals(49152,index.size());
        assertFalse(pending.contains(new BlockPos(-1,0,-1)));assertTrue(index.contains(new BlockPos(-1,0,-1)));
        index.remove(new BlockPos(0,0,0));assertTrue(pending.contains(BlockPos.ZERO));
        pending.clear();assertEquals(49151,index.size());assertTrue(pending.isEmpty());
    }
    @Test void neighborhoodRelightMergeDoesNotWalkBlockCoordinates() {
        // A full 3x3 neighborhood, 256 blocks tall: 589,824 coordinates per light packet before this fix.
        var chunks=new ArrayList<BuildingPendingSet>();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var index=new BuildingPendingSet();for(int y=0;y<256;y++)for(int dx=0;dx<16;dx++)for(int dz=0;dz<16;dz++)index.add(new BlockPos(x*16+dx,y,z*16+dz));chunks.add(index);
        }
        var pending=new BuildingPendingSet();long begin=System.nanoTime();
        for(int repeats=0;repeats<100;repeats++)for(var index:chunks)pending.addAll(index);
        System.out.println("BUILDING_RELIGHT_MASK_MERGE 100 neighborhoods ms="+(System.nanoTime()-begin)/1_000_000d);
        assertEquals(589824,pending.size());pending.removeChunk(0,0);assertEquals(524288,pending.size());
        int processed=0;for(var it=pending.iterator();it.hasNext()&&processed<64;processed++){it.next();it.remove();}
        assertEquals(64,processed);assertEquals(524224,pending.size());
    }
}

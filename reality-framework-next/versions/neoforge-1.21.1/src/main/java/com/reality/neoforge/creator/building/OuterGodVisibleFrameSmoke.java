package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import com.reality.common.diagnostics.PipelineMetrics;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Opt-in, copied-world QA. Observe all terrain vertex buffer replacements after drawing;
 * resolve the earliest complete view retrospectively, even when offscreen work continues.
 * Sorting uses index buffers and does not count as a change to terrain or baked lighting. */
final class OuterGodVisibleFrameSmoke {
    private static final boolean ENABLED = "1".equals(System.getenv("RF_VISIBLE_FRAME_AUDIT"));
    private static final Gson JSON = new Gson();
    private static final ArrayList<Frame> frames = new ArrayList<>();
    private static int[] changedAt;
    private static int[] watchList,watchFrom;
    private static int watchCount,regionSlots;
    private static Object[][] liveSlots;
    private static final ArrayList<Region> regions = new ArrayList<>();
    private static Object manager;
    private static Field visitedFrame, allocations;
    private static MethodHandle lastVisit;
    private static int vertexPasses;
    private static int tracedSections;
    private static AABB[] sectionBoxes;
    private static LongAdder uploadCalls;
    private static long seenUploads;
    private static int seenVisit;
    private static BitSet traversal;
    private static Object[] emptyAllocations;
    private static long captureNanos;
    private static boolean measuring;
    private record Frame(double ms,double duration,double x,double y,double z,boolean focused,boolean insideShip,boolean clear,BitSet traversal,Frustum frustum,long probeNs) {}
    private record Region(Object[] sections,Map<?,?> storage,Object[] passes,AABB[] boxes,
                          AABB bounds,Object[][] previous,int offset) {}
    static boolean enabled(){return ENABLED;}

    private static Field field(Class<?> type,String name) throws ReflectiveOperationException {
        var value=type.getDeclaredField(name); value.setAccessible(true);return value;
    }
    static void prepare(Long2ObjectMap<?> target)throws Exception{
        if(manager==null)initRenderer(target);
    }

    // All coordinates inside the switching scene plus a one-column light apron, at all loaded heights.
    // Cache the renderer's own references for this existing flight. No mesh copies or GPU readbacks.
    private static void initRenderer(Long2ObjectMap<?> target)throws Exception{
        int minX=Integer.MAX_VALUE,maxX=Integer.MIN_VALUE,minZ=Integer.MAX_VALUE,maxZ=Integer.MIN_VALUE;
        for(long key:target.keySet()){
            int x=BlockPos.getX(key),z=BlockPos.getZ(key);
            minX=Math.min(x,minX);maxX=Math.max(x,maxX);minZ=Math.min(z,minZ);maxZ=Math.max(z,maxZ);
        }
        var rendererClass=Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
        var renderer=rendererClass.getMethod("instance").invoke(null);
        manager=field(rendererClass,"renderSectionManager").get(renderer);
        visitedFrame=field(manager.getClass(),"lastUpdatedFrame");
        var map=(Long2ReferenceMap<?>)field(manager.getClass(),"sectionByPosition").get(manager);
        String base="net.caffeinemc.mods.sodium.client.render.chunk.";
        var section=Class.forName(base+"RenderSection");var region=Class.forName(base+"region.RenderRegion");
        var passes=(Object[])Class.forName(base+"terrain.DefaultTerrainRenderPasses").getField("ALL").get(null);vertexPasses=passes.length;
        allocations=field(Class.forName(base+"data.SectionRenderDataStorage"),"vertexAllocations");
        var getRegion=section.getMethod("getRegion");var getPosition=section.getMethod("getPosition");
        lastVisit=MethodHandles.publicLookup().unreflect(section.getMethod("getLastVisibleFrame")).asType(MethodType.methodType(int.class,Object.class));
        var regSections=field(region,"sections");var regStorage=field(region,"sectionRenderData");
        var local=Class.forName(base+"LocalSectionIndex");
        var ux=local.getMethod("unpackX",int.class);var uy=local.getMethod("unpackY",int.class);var uz=local.getMethod("unpackZ",int.class);
        int[][] offsets=null;
        var seen=new IdentityHashMap<Object,Boolean>();int offset=0;
        for(var entry:map.long2ReferenceEntrySet()){
            var coord=SectionPos.of(entry.getLongKey());
            if(coord.x()<minX-1||coord.x()>maxX+1||coord.z()<minZ-1||coord.z()>maxZ+1)continue;
            Object owner=getRegion.invoke(entry.getValue());
            if(seen.put(owner,Boolean.TRUE)!=null)continue;
            var sections=(Object[])regSections.get(owner);var boxes=new AABB[sections.length];AABB bounds=null;
            if(offsets==null){
                offsets=new int[sections.length][3];
                for(int i=0;i<sections.length;i++)offsets[i]=new int[]{(int)ux.invoke(null,i),(int)uy.invoke(null,i),(int)uz.invoke(null,i)};
            }
            int live=0;while(sections[live]==null)live++;
            var anchor=(SectionPos)getPosition.invoke(sections[live]);
            int rx=anchor.x()-offsets[live][0],ry=anchor.y()-offsets[live][1],rz=anchor.z()-offsets[live][2];
            // Sodium materializes some initially empty slots after the switch. They must
            // participate even on preceding frames that have no geometry at this coordinate.
            for(int i=0;i<sections.length;i++){
                int sx=rx+offsets[i][0],sy=ry+offsets[i][1],sz=rz+offsets[i][2];
                if(sections[i]!=null&&!SectionPos.of(sx,sy,sz).equals(getPosition.invoke(sections[i])))throw new AssertionError("Unexpected renderer slot coordinates");
                int x=sx*16,y=sy*16,z=sz*16;
                boxes[i]=new AABB(x,y,z,x+16,y+16,z+16);
                bounds=bounds==null?boxes[i]:bounds.minmax(boxes[i]);tracedSections++;
            }
            regions.add(new Region(sections,(Map<?,?>)regStorage.get(owner),passes,boxes,bounds,new Object[passes.length][],offset));
            offset+=sections.length;
        }
        if(regions.isEmpty()||tracedSections<target.size())throw new AssertionError("Incomplete Sodium section coverage "+tracedSections);
        changedAt=new int[offset];emptyAllocations=new Object[regions.get(0).sections.length];sectionBoxes=new AABB[offset];
        regionSlots=emptyAllocations.length;liveSlots=new Object[regions.size()][];
        watchList=new int[offset];watchFrom=new int[offset];Arrays.fill(watchFrom,Integer.MAX_VALUE);
        for(var r:regions){
            System.arraycopy(r.boxes,0,sectionBoxes,r.offset,r.boxes.length);
            liveSlots[r.offset/regionSlots]=r.sections;
            for(int i=0;i<r.boxes.length;i++){
                var b=r.boxes[i];
                if(target.containsKey(BlockPos.asLong((int)b.minX>>4,(int)b.minY>>4,(int)b.minZ>>4)))watch(r.offset+i,-1);
            }
        }
        var totals=field(PipelineMetrics.class,"TOTALS").get(null);
        var counters=(Object[][])field(totals.getClass(),"counters").get(totals);
        var counter=counters[PipelineMetrics.Stage.SODIUM_UPLOAD.ordinal()][PipelineMetrics.Role.CLIENT_MAIN.ordinal()];
        uploadCalls=(LongAdder)field(counter.getClass(),"calls").get(counter);
        captureMeshes(-1);
    }
    private static void watch(int slot,int firstFrame){
        if(watchFrom[slot]!=Integer.MAX_VALUE)return;
        watchList[watchCount++]=slot;watchFrom[slot]=firstFrame;seenVisit=Integer.MIN_VALUE;
    }
    private static void captureMeshes(int frame)throws IllegalAccessException{
        for(var r:regions)for(int p=0;p<vertexPasses;p++){
            Object storage=r.storage.get(r.passes[p]);
            if(storage==null && r.previous[p]==null)continue;
            Object[] current=storage==null?emptyAllocations:(Object[])allocations.get(storage);
            Object[] last=r.previous[p];
            if(last==null)r.previous[p]=last=new Object[current.length];
            // A sort replaces indices, never these vertices. Empty -> geometry and removal count too.
            for(int i=Arrays.mismatch(last,current);i>=0 && i<last.length;i++){
                if(last[i]==current[i])continue;
                if(current[i]!=null)watch(r.offset+i,frame);
                if(frame>=0)changedAt[r.offset+i]=frame;
                last[i]=current[i];
            }
            if(storage==null)r.previous[p]=null;
        }
    }
    static void begin(){
        try{captureMeshes(-1);}catch(Exception ex){throw new IllegalStateException(ex);}
        Arrays.fill(changedAt,-1);frames.clear();captureNanos=0;measuring=true;seenVisit=Integer.MIN_VALUE;seenUploads=uploadCalls.sum();
        for(int i=0;i<watchCount;i++)watchFrom[watchList[i]]=-1;
    }
    static void frame(RenderLevelStageEvent event,long now,long previous,long startTime)throws Throwable{
        if(!measuring)return;
        long cost=System.nanoTime();int index=frames.size();long uploaded=uploadCalls.sum();
        if(uploaded!=seenUploads){captureMeshes(index);seenUploads=uploaded;}
        int visited=visitedFrame.getInt(manager);
        if(visited!=seenVisit){
            seenVisit=visited;traversal=new BitSet(changedAt.length);
            for(int j=0;j<watchCount;j++){
                int slot=watchList[j];
                // Before a section exists the old traversal cannot certify occlusion.
                // If it subsequently gains geometry, take the camera frustum as the bound.
                Object s=liveSlots[slot/regionSlots][slot%regionSlots];
                if(s==null || (int)lastVisit.invokeExact(s)==visited)traversal.set(slot);
            }
        }
        // Immutable traversal and per-frame camera snapshots let us do every frustum test after play.
        var frustum=new Frustum(event.getFrustum());
        var eye=event.getCamera().getPosition();var mc=Minecraft.getInstance();
        var eyePos=BlockPos.containing(eye);
        boolean insideShip=eye.x>=-31&&eye.x<148&&eye.y>=80&&eye.y<136&&eye.z>=-8&&eye.z<69;
        boolean clear=!mc.level.getBlockState(eyePos).isSolidRender(mc.level,eyePos);
        long spent=System.nanoTime()-cost;captureNanos+=spent;
        frames.add(new Frame((now-startTime)/1e6,(now-previous)/1e6,eye.x,eye.y,eye.z,mc.isWindowActive(),insideShip,clear,traversal,frustum,spent));
    }
    static void finish(Path report,int leg)throws Exception{
        measuring=false;
        int[] before=changedAt.clone();
        captureMeshes(frames.size()-1);
        if(!Arrays.equals(before,changedAt))throw new AssertionError("Vertex buffers changed outside the recorded upload events");
        var pending=new BitSet(changedAt.length);var byFrame=new ArrayList<BitSet>(frames.size());
        for(int i=0;i<frames.size();i++)byFrame.add(null);
        for(int i=0;i<changedAt.length;i++)if(changedAt[i]>=0){
            pending.set(i);int f=changedAt[i];var group=byFrame.get(f);
            if(group==null){group=new BitSet();byFrame.set(f,group);}group.set(i);
        }
        int replacements=pending.cardinality(),first=-1,lastIncomplete=-1;
        var late=new BitSet();
        for(int j=0;j<watchCount;j++)if(watchFrom[watchList[j]]>=0)late.set(watchList[j]);
        var csv=new StringBuilder("index,end_ms,frame_ms,x,y,z,focused,inside_ship_box,unobstructed_eye,traversed_sections,unfinished_visible,probe_us\n");
        for(int i=0;i<frames.size();i++){
            if(byFrame.get(i)!=null)pending.andNot(byFrame.get(i));
            var f=frames.get(i);var unfinished=(BitSet)pending.clone();unfinished.and(f.traversal);
            // Previously empty vanilla terrain outside the authored footprint can gain a mesh.
            // Before first discovery include it conservatively if it lies in the camera frustum.
            for(int slot=late.nextSetBit(0);slot>=0;slot=late.nextSetBit(slot+1))
                if(watchFrom[slot]>i&&pending.get(slot))unfinished.set(slot);
            int n=0;
            for(int slot=unfinished.nextSetBit(0);slot>=0;slot=unfinished.nextSetBit(slot+1))
                if(f.frustum.isVisible(sectionBoxes[slot]))n++;
            if(first<0 && n==0 && !f.traversal.isEmpty())first=i;
            if(n>0)lastIncomplete=i;
            csv.append(i).append(',').append(f.ms).append(',').append(f.duration).append(',').append(f.x).append(',').append(f.y).append(',').append(f.z)
                .append(',').append(f.focused).append(',').append(f.insideShip).append(',').append(f.clear).append(',').append(f.traversal.cardinality())
                .append(',').append(n).append(',').append(f.probeNs/1000d).append('\n');
        }
        if(first<0||replacements==0)throw new AssertionError("No completed terrain view or no mesh transition");
        Files.writeString(report.resolve("visible-frames-"+leg+".csv"),csv);
        Files.writeString(report.resolve("visible-view-"+leg+".json"),JSON.toJson(Map.of("firstFullFrame",first,"firstFullMs",frames.get(first).ms,
            "lastIncompleteFrame",lastIncomplete,"trackedSections",tracedSections,"changedVertexSections",replacements,
            "framesThroughGlobal",frames.size(),"globalCertifiedMs",frames.get(frames.size()-1).ms,"totalProbeMs",captureNanos/1e6,
            "visibilityCandidates",watchCount,"lateCandidates",late.cardinality())));
    }
}

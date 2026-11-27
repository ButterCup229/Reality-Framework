package com.reality.neoforge.client.render.block;

import com.reality.neoforge.creator.building.BuildingTransferTuning;
import net.minecraft.client.Minecraft;

/** Tracks client light publications and measures their duration. Live passes run to completion. */
public final class ClientLightScheduler {
    // Only the isolated interruption fixture injects a deadline to exercise mid-wave edits/unloads.
    private static final boolean INTERRUPT_FIXTURE = Boolean.getBoolean("reality.buildingCacheSmoke");
    private static final LightFrameBudget BUDGET = INTERRUPT_FIXTURE
            ? new LightFrameBudget(System::nanoTime, 3_000_000L, 2_000_000L)
            : LightFrameBudget.untimed(System::nanoTime);
    public static boolean uncapped() { return !INTERRUPT_FIXTURE; }
    private static long slices, yielded, maxNanos;
    public enum Phase { CHECKS, TRIM, DECREASE, INCREASE, STORAGE, PUBLISH }
    private static final long[] phaseMax=new long[Phase.values().length];
    private static net.minecraft.client.multiplayer.ClientLevel pendingWorld;
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap pendingSections=new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static int publishingBuilding;
    private static long workflowWaves,workflowChecks,workflowPublications;
    private ClientLightScheduler() {}
    public static boolean enabled() { return BuildingTransferTuning.frameLightWork(); }
    public static boolean workflowEnabled(){
        return BuildingTransferTuning.buildingWorkflow()&&(com.reality.neoforge.compat.sodium.SodiumMainWorld.supportsBuildingWorkflow()
                ||BuildingTransferTuning.workflowExperiment());
    }
    public static void beginFrame() { var level=Minecraft.getInstance().level;if(StructureFirstLight.ENABLED && pendingWorld!=level)StructureFirstLight.clear();BUDGET.beginFrame(level);current(level);SpatialBuildingLight.frame(level); }
    private static void current(net.minecraft.client.multiplayer.ClientLevel level){if(pendingWorld!=level){pendingWorld=level;pendingSections.clear();publishingBuilding=0;}}
    public static void clear() { SpatialBuildingLight.clear();if(StructureFirstLight.ENABLED)StructureFirstLight.clear();BUDGET.beginFrame(null);current(null);pendingSections.clear();publishingBuilding=0;workflowWaves=workflowChecks=workflowPublications=0;slices=yielded=maxNanos=0; java.util.Arrays.fill(phaseMax,0); }
    /** One lease per engine/queued section; an active wave retains its lease until
     * native light arrays are published. Another edit may acquire a second lease. */
    public static void retain(net.minecraft.client.multiplayer.ClientLevel level,net.minecraft.core.SectionPos section){retain(level,section.asLong());}
    public static void retain(net.minecraft.client.multiplayer.ClientLevel level,long section){current(level);pendingSections.addTo(section,1);}
    public static void release(net.minecraft.client.multiplayer.ClientLevel level,it.unimi.dsi.fastutil.longs.LongSet sections){
        if(pendingWorld!=level)return;
        for(long key:sections){int count=pendingSections.get(key);if(count<=1)pendingSections.remove(key);else pendingSections.put(key,count-1);}
    }
    public static void release(net.minecraft.client.multiplayer.ClientLevel level,java.util.List<net.minecraft.core.SectionPos> sections){
        if(pendingWorld!=level)return;
        for(var section:sections){long key=section.asLong();int count=pendingSections.get(key);if(count<=1)pendingSections.remove(key);else pendingSections.put(key,count-1);}
    }
    public static boolean pendingNear(net.minecraft.core.SectionPos section){
        if(pendingSections.isEmpty())return false;
        for(int x=section.x()-1;x<=section.x()+1;x++)for(int y=section.y()-1;y<=section.y()+1;y++)for(int z=section.z()-1;z<=section.z()+1;z++)
            if(pendingSections.containsKey(net.minecraft.core.SectionPos.asLong(x,y,z)))return true;
        return false;
    }
    public static void waveStarted(int checks){workflowWaves++;workflowChecks+=checks;}
    public static void beginBuildingPublication(){publishingBuilding++;workflowPublications++;}
    public static void endBuildingPublication(){if(--publishingBuilding<0)throw new IllegalStateException("Unbalanced building light publication");}
    public static boolean publishingBuilding(){return publishingBuilding>0;}
    public record WorkflowDiagnostics(long waves,long checks,long publications,int pendingSections){}
    public static WorkflowDiagnostics workflowDiagnostics(){return new WorkflowDiagnostics(workflowWaves,workflowChecks,workflowPublications,pendingSections.size());}
    public static LightFrameBudget.Ticket open(Object layer) {
        return BUDGET.open(Minecraft.getInstance().level, layer);
    }
    public static void finished(LightFrameBudget.Ticket ticket, boolean complete) {
        slices++; if(!complete)yielded++; maxNanos=Math.max(maxNanos,ticket.elapsedNanos());
    }
    public static void phase(Phase phase,long nanos){phaseMax[phase.ordinal()]=Math.max(phaseMax[phase.ordinal()],nanos);}
    public record Diagnostics(long slices,long yielded,long maxNanos,long checksMaxNanos,long trimMaxNanos,
            long decreaseMaxNanos,long increaseMaxNanos,long storageMaxNanos,long publishMaxNanos) {}
    public static Diagnostics diagnostics(){return new Diagnostics(slices,yielded,maxNanos,phaseMax[0],phaseMax[1],phaseMax[2],phaseMax[3],phaseMax[4],phaseMax[5]);}
}

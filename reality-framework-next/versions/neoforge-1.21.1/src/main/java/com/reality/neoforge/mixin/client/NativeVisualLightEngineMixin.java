package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.common.diagnostics.PipelineMetrics;
import com.reality.neoforge.client.render.block.ClientLightWorkQueue;
import com.reality.neoforge.client.render.block.ParallelLightPulls;
import com.reality.neoforge.client.render.block.StructureFirstLight;
import com.reality.neoforge.client.render.block.ClientLightScheduler;
import com.reality.neoforge.client.render.block.LightFrameBudget;
import com.reality.neoforge.creator.building.BuildingTransferTuning;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import com.reality.neoforge.client.render.block.NativeBlockVisuals;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The integrated server shares this class, so client registration alone is NOT an isolation guard. */
@Mixin(LightEngine.class)
public abstract class NativeVisualLightEngineMixin implements com.reality.neoforge.client.render.block.PreparedSkyLight.Access {
    @Shadow @Final protected LightChunkGetter chunkSource;
    @Shadow @Final protected LayerLightSectionStorage<?> storage;
    @Shadow protected abstract void enqueueIncrease(long pos, long entry);
    public boolean reality$ownsSkyInputs(com.reality.neoforge.client.render.block.PreparedSkyLight.Inputs input){
        return chunkSource==input&&(Object)this instanceof net.minecraft.world.level.lighting.SkyLightEngine;
    }
    public void reality$enableSkyColumn(long column){((UpdatingLightLayerAccess)storage).reality$enableColumn(column,true);}
    public net.minecraft.world.level.chunk.DataLayer reality$writableSkyLayer(long section){return ((UpdatingLightLayerAccess)storage).reality$writable(section);}
    public void reality$queueSkySource(long position,long directions){enqueueIncrease(position,directions);}
    @Unique private ParallelLightPulls reality$pulls;
    @Unique private int reality$extraDecreases;
    @Shadow @Final @Mutable private LongArrayFIFOQueue decreaseQueue;
    @Shadow @Final @Mutable private LongArrayFIFOQueue increaseQueue;
    @Shadow @Final @Mutable private LongOpenHashSet blockNodesToCheck;
    @Unique private LightFrameBudget.Ticket reality$lightTicket;
    @Unique private boolean reality$waveActive;
    @Unique private LongOpenHashSet reality$nextChecks;
    @Unique private LongIterator reality$checksIterator;
    @Unique private long reality$checksStarted;
    @Unique private com.reality.neoforge.client.render.block.BuildingLightChecks reality$buildingChecks;
    @Unique private com.reality.neoforge.client.render.block.BuildingLightChecks.Wave reality$buildingWave;
    @Unique private net.minecraft.client.multiplayer.ClientLevel reality$buildingWorld;
    @Unique private long reality$buildingWaveId;
    @Inject(method="checkBlock",at=@At("HEAD"),cancellable=true)
    private void reality$deferNewChecks(BlockPos pos,CallbackInfo ci){
        if(chunkSource instanceof ClientChunkCache&&ClientLightScheduler.workflowEnabled()
                &&Minecraft.getInstance().isSameThread()
                &&com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().capturingBuilding()){
            if (StructureFirstLight.ENABLED && StructureFirstLight.capture(this, Minecraft.getInstance().level, pos)) {
                ci.cancel();
                return;
            }
            if(reality$buildingChecks==null){reality$buildingChecks=new com.reality.neoforge.client.render.block.BuildingLightChecks();reality$buildingWorld=Minecraft.getInstance().level;}
            if(reality$buildingChecks.add(pos))ClientLightScheduler.retain(reality$buildingWorld,
                    com.reality.neoforge.client.render.block.BuildingLightChecks.section(pos));
        }
        if(!reality$waveActive)return;
        // A new edit must run AFTER the old increases. Mixing its decrease into
        // an unfinished wave lets a stale increase restore the removed source.
        if(reality$nextChecks==null)reality$nextChecks=new LongOpenHashSet();
        reality$nextChecks.add(pos.asLong());ci.cancel();
    }
    @Inject(method="hasLightWork",at=@At("HEAD"),cancellable=true)
    private void reality$releasedChecks(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> result) {
        if (StructureFirstLight.ENABLED && chunkSource instanceof ClientChunkCache && Minecraft.getInstance().isSameThread()
                && StructureFirstLight.ready(this)) result.setReturnValue(true);
    }
    @Inject(method="<init>",at=@At("RETURN"))
    private void reality$clientQueues(CallbackInfo ci){
        if(chunkSource instanceof com.reality.neoforge.client.render.block.BuildingLightVolume){
            var queues=ClientLightWorkQueue.workerPair();
            decreaseQueue=queues[0];increaseQueue=queues[1];
        }else if(chunkSource instanceof ClientChunkCache && BuildingTransferTuning.lightQueueReuse()){
            decreaseQueue=new ClientLightWorkQueue();
            increaseQueue=new ClientLightWorkQueue();
        }
    }
    @WrapMethod(method="runLightUpdates")
    private int reality$measurePropagation(Operation<Integer> original){
        if(!(chunkSource instanceof ClientChunkCache))return original.call();
        if (StructureFirstLight.ENABLED && Minecraft.getInstance().isSameThread() && !reality$waveActive
                && (reality$buildingChecks == null || reality$buildingChecks.isEmpty()) && StructureFirstLight.ready(this)) {
            var level = Minecraft.getInstance().level;
            var batch = StructureFirstLight.take(this, level);
            if (batch != null) {
                // No iterator owns this set between waves. Keep unrelated checks received
                // since the last wave and transfer the large set without copying it.
                if (!blockNodesToCheck.isEmpty()) batch.positions.addAll(blockNodesToCheck);
                blockNodesToCheck = batch.positions;
                reality$buildingChecks = batch.checks;
                reality$buildingWorld = level;
                batch.checks.forEachSection(section -> ClientLightScheduler.retain(level, section));
            }
        }
        var previous = reality$lightTicket;
        var ticket = ClientLightScheduler.enabled() && Minecraft.getInstance().isSameThread()
                ? ClientLightScheduler.open(this) : null;
        reality$lightTicket = ticket;
        try(var metric=PipelineMetrics.begin(PipelineMetrics.Stage.LIGHT_PROPAGATION)){
            if(ticket!=null&&!ticket.available())return 0;
            if(ticket!=null&&!reality$waveActive&&reality$buildingChecks!=null&&!reality$buildingChecks.isEmpty()){
                // Observe the existing native wave. Building and ordinary checks
                // share its next set, so neither stream can starve the other.
                reality$buildingWave=reality$buildingChecks.take();
                ClientLightScheduler.waveStarted(reality$buildingWave.checkCount());
                reality$buildingWaveId=com.reality.common.diagnostics.BuildingFlowTrace.id();
                com.reality.common.diagnostics.BuildingFlowTrace.point("LIGHT_WAVE_BEGIN",reality$buildingWaveId,
                        reality$buildingWave.sections().iterator().nextLong(),"",-1);
            }
            if(ticket!=null)reality$waveActive=true;
            int work=original.call();metric.units(work);return work;
        }finally{
            if(ticket!=null){
                boolean complete=reality$waveComplete();
                reality$waveActive=!complete;
                if(complete){
                    reality$checksIterator=null;
                    if(reality$buildingWave!=null){
                        ClientLightScheduler.release(reality$buildingWorld,reality$buildingWave.sections());
                        com.reality.common.diagnostics.BuildingFlowTrace.point("LIGHT_WAVE_END",reality$buildingWaveId,
                                reality$buildingWave.sections().iterator().nextLong(),"",reality$buildingWave.checkCount());
                        reality$buildingWave=null;
                    }
                    if(reality$nextChecks!=null){
                        // Both sets are engine-owned. Swap instead of copying a large
                        // next wave on the frame that publishes the previous one.
                        blockNodesToCheck=reality$nextChecks;reality$nextChecks=null;
                    }
                }
                ticket.close();ClientLightScheduler.finished(ticket,complete);
            }
            reality$lightTicket=previous;
            if(decreaseQueue instanceof ClientLightWorkQueue queue)queue.finishBatch();
            if(increaseQueue instanceof ClientLightWorkQueue queue)queue.finishBatch();
        }
    }

    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;iterator()Lit/unimi/dsi/fastutil/longs/LongIterator;"))
    private LongIterator reality$resumeChecks(LongOpenHashSet nodes,Operation<LongIterator> original){
        if(reality$lightTicket==null)return original.call(nodes);
        reality$checksStarted=System.nanoTime();
        // Starting a new iterator every frame repeatedly scans the cleared prefix
        // of a large hash table. New arrivals are isolated in nextChecks, so this
        // wave's iterator can safely resume across frames without rescanning it.
        if(reality$checksIterator==null)reality$checksIterator=original.call(nodes);
        return reality$checksIterator;
    }

    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongIterator;hasNext()Z"))
    private boolean reality$boundedChecks(LongIterator iterator,Operation<Boolean> original){
        return original.call(iterator)&&(reality$lightTicket==null||reality$lightTicket.step());
    }
    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongIterator;nextLong()J"))
    private long reality$consumeCheck(LongIterator iterator,Operation<Long> original){
        long pos=original.call(iterator);
        // Remove only the node actually consumed. Unvisited nodes must survive the yield.
        if(reality$lightTicket!=null)iterator.remove();
        return pos;
    }
    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;clear()V"))
    private void reality$retainChecks(LongOpenHashSet nodes,Operation<Void> original){
        if(reality$lightTicket==null)original.call(nodes);
        else ClientLightScheduler.phase(ClientLightScheduler.Phase.CHECKS,System.nanoTime()-reality$checksStarted);
    }
    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;trim(I)Z"))
    private boolean reality$trimFinishedChecks(LongOpenHashSet nodes,int size,Operation<Boolean> original){
        if(reality$lightTicket==null)return original.call(nodes,size);
        if(!nodes.isEmpty())return false;
        long start=System.nanoTime();try{return original.call(nodes,size);}
        finally{ClientLightScheduler.phase(ClientLightScheduler.Phase.TRIM,System.nanoTime()-start);}
    }
    @WrapMethod(method="propagateDecreases")
    private int reality$measureDecrease(Operation<Integer> original){
        if(reality$lightTicket==null)return original.call();long start=System.nanoTime();
        if (ParallelLightPulls.ENABLED && reality$buildingWave != null && reality$pulls == null
                && ((Object)this instanceof net.minecraft.world.level.lighting.BlockLightEngine
                || (Object)this instanceof net.minecraft.world.level.lighting.SkyLightEngine)) reality$pulls = new ParallelLightPulls();
        reality$extraDecreases = 0;
        if (reality$pulls != null) reality$pulls.beginPass();
        try{return original.call() + reality$extraDecreases;}finally{ClientLightScheduler.phase(ClientLightScheduler.Phase.DECREASE,System.nanoTime()-start);}
    }
    @WrapMethod(method="propagateIncreases")
    private int reality$measureIncrease(Operation<Integer> original){
        if(reality$lightTicket==null)return original.call();long start=System.nanoTime();
        try{return original.call();}finally{ClientLightScheduler.phase(ClientLightScheduler.Phase.INCREASE,System.nanoTime()-start);}
    }
    @WrapOperation(method="propagateDecreases",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongArrayFIFOQueue;isEmpty()Z"))
    private boolean reality$boundedDecreases(LongArrayFIFOQueue queue,Operation<Boolean> original){
        if (original.call(queue)) return true;
        if (reality$lightTicket == null) return false;
        if (!blockNodesToCheck.isEmpty() || !reality$lightTicket.step()) return true;
        if (reality$pulls != null && reality$buildingWave != null && queue instanceof ClientLightWorkQueue paged) {
            int consumed = reality$pulls.consume(paged,
                    section -> ((UpdatingLightLayerAccess) storage).reality$getLayer(section, true), this::enqueueIncrease, reality$lightTicket);
            if (consumed < 0) return true;
            if (consumed > 0) {
                reality$extraDecreases += consumed;
                return queue.isEmpty() || !reality$lightTicket.step();
            }
        }
        return false;
    }
    @WrapOperation(method="propagateIncreases",at=@At(value="INVOKE",target="Lit/unimi/dsi/fastutil/longs/LongArrayFIFOQueue;isEmpty()Z"))
    private boolean reality$boundedIncreases(LongArrayFIFOQueue queue,Operation<Boolean> original){
        // Never let increases overtake this wave's unfinished checks/decreases.
        // Later edits wait in nextChecks. Vanilla still consumes each complete pair.
        return original.call(queue)||(reality$lightTicket!=null&&(!blockNodesToCheck.isEmpty()||!decreaseQueue.isEmpty()||!reality$lightTicket.step()));
    }
    @Unique private boolean reality$waveComplete(){
        return reality$lightTicket==null||(blockNodesToCheck.isEmpty()&&decreaseQueue.isEmpty()&&increaseQueue.isEmpty());
    }
    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/lighting/LayerLightSectionStorage;markNewInconsistencies(Lnet/minecraft/world/level/lighting/LightEngine;)V"))
    private void reality$commitAfterWave(LayerLightSectionStorage<?> storage,LightEngine<?,?> engine,Operation<Void> original){
        // Received arrays and section removals belong after the propagation wave.
        // Committing halfway could invalidate queued positions or overwrite repairs.
        if(reality$waveComplete()){
            boolean building=reality$buildingWave!=null||(reality$buildingChecks!=null&&!reality$buildingChecks.isEmpty());if(building)ClientLightScheduler.beginBuildingPublication();
            long start=System.nanoTime();try{original.call(storage,engine);}
            finally{if(chunkSource instanceof com.reality.neoforge.client.render.block.PreparedSkyLight.Probe probe)probe.recordSkyStorage(false,System.nanoTime()-start);if(building)ClientLightScheduler.endBuildingPublication();if(reality$lightTicket!=null)ClientLightScheduler.phase(ClientLightScheduler.Phase.STORAGE,System.nanoTime()-start);}
        }
    }
    @WrapOperation(method="runLightUpdates",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/lighting/LayerLightSectionStorage;swapSectionMap()V"))
    private void reality$publishAfterWave(LayerLightSectionStorage<?> storage,Operation<Void> original){
        if(reality$waveComplete()){
            boolean building=reality$buildingWave!=null||(reality$buildingChecks!=null&&!reality$buildingChecks.isEmpty());if(building)ClientLightScheduler.beginBuildingPublication();
            long start=System.nanoTime();try{original.call(storage);}
            finally{if(chunkSource instanceof com.reality.neoforge.client.render.block.PreparedSkyLight.Probe probe)probe.recordSkyStorage(true,System.nanoTime()-start);if(building)ClientLightScheduler.endBuildingPublication();if(reality$lightTicket!=null)ClientLightScheduler.phase(ClientLightScheduler.Phase.PUBLISH,System.nanoTime()-start);}
        }
    }
    @ModifyReturnValue(method="getState",at=@At("RETURN"))
    private BlockState reality$observerLightState(BlockState actual,BlockPos pos){
        return chunkSource instanceof ClientChunkCache?NativeBlockVisuals.resolve(actual,pos):actual;
    }
}

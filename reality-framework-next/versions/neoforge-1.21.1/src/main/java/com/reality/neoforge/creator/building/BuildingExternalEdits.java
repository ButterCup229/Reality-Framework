package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** External tools submit immutable sections, never native chunk writes. A batch is
 * prepared off the live card over several ticks, then committed once. */
public final class BuildingExternalEdits {
    public interface Cursor {
        boolean hasNext();
        Map<BlockPos,BlockState> next() throws Exception; // at most 4096 coordinates
    }
    record Target(String scene,String card,String dimension) {}
    private static final class Job {
        final ServerPlayer editor;final Target target;final Cursor cursor;
        final BuildingPendingSet positions=new BuildingPendingSet();
        BuildingScene.Recording before,prepared;long revision;boolean failed,committed;
        Iterator<BlockPos> updates;
        Job(ServerPlayer p,Target target,Cursor cursor){this.editor=p;this.target=target;this.cursor=cursor;}
    }
    private static final Map<UUID,ArrayDeque<Job>> jobs=new LinkedHashMap<>();
    public static void submit(ServerPlayer p,Cursor cursor){
        var target=BuildingSceneService.externalTarget(p);
        if(target==null)throw new IllegalStateException("请先锁定需要编辑的建筑卡");
        var queue=jobs.computeIfAbsent(p.getUUID(),id->new ArrayDeque<>());
        // Keep native Axiom packet order (including undo); never merge two operations.
        if(queue.size()>=32)throw new IllegalStateException("Axiom 操作尚未处理完，请等待后重试");
        queue.add(new Job(p,target,cursor));
    }
    static boolean busy(String scene){return jobs.values().stream().flatMap(Collection::stream).anyMatch(j->j.target.scene.equals(scene));}
    static void cancelUncommitted(ServerPlayer p){var queue=jobs.get(p.getUUID());if(queue!=null)for(var job:queue)if(!job.committed)job.failed=true;}
    static com.google.gson.JsonObject status(ServerPlayer p){
        var queue=jobs.get(p.getUUID());if(queue==null||queue.isEmpty())return null;var job=queue.peek();var out=new com.google.gson.JsonObject();
        out.addProperty("pending",queue.size());out.addProperty("positions",job.positions.size());out.addProperty("phase",job.failed?"correcting":job.committed?"applying":"preparing");return out;
    }
    static void clear(){jobs.clear();}
    static void finishCommittedBeforeStop(){
        // Graceful shutdown may occur between the structural commit and its sliced native updates.
        for(var queue:jobs.values())for(var job:queue)if(job.committed)BuildingSceneService.externalFinishNative(job.prepared,job.positions);
    }
    static void tick(MinecraftServer server){
        long deadline=System.nanoTime()+4_000_000L;
        for(var it=jobs.entrySet().iterator();it.hasNext()&&System.nanoTime()<deadline;){
            var entry=it.next();var queue=entry.getValue();var job=queue.peek();var p=server.getPlayerList().getPlayer(entry.getKey());
            if(p==null){if(!job.committed){it.remove();continue;}p=job.editor;}
            try{
                if(job.before==null&&!job.failed){var current=BuildingSceneService.externalEntry(p,job.target);job.before=current.draft();job.prepared=job.before;job.revision=current.revision();}
                if(job.updates!=null){
                    var batch=new HashSet<BlockPos>();for(int n=0;n<4096&&job.updates.hasNext();n++)batch.add(job.updates.next());
                    BuildingSceneService.externalRefresh(p,job.prepared,batch,job.committed);
                    if(!job.updates.hasNext())queue.remove();
                }else if(job.cursor.hasNext()){
                    var slice=job.cursor.next();if(slice.size()>4096)throw new IllegalArgumentException("外部编辑分片过大");
                    job.positions.addAll(slice.keySet());
                    if(!job.failed)job.prepared=BuildingSceneService.externalPrepare(p,job.target,job.prepared,job.revision,slice);
                    // Failed optimistic client edits are corrected as the cursor drains.
                    else BuildingSceneService.externalRefresh(p,null,slice.keySet(),false);
                }else{
                    if(!job.failed){BuildingSceneService.externalCommit(p,job.target,job.before,job.prepared,job.revision);job.committed=true;BuildingSceneService.externalCommitted(p,job.before,job.prepared);}
                    job.updates=job.positions.iterator();
                }
            }catch(Exception error){
                if(job.committed){
                    RealityMod.LOGGER.error("Axiom edit saved; projection retry required",error);BuildingSceneService.externalInvalidate(job.prepared);queue.remove();
                    if(queue.isEmpty())it.remove();continue;
                }
                boolean wasFailed=job.failed;
                if(!job.failed){p.sendSystemMessage(Component.literal("[建筑 · Axiom] 未提交此批修改："+error.getMessage()));RealityMod.LOGGER.warn("Axiom building edit not committed: {}",error.toString());}
                job.failed=true;
                // Cursor decoding errors cannot be retried forever. Collected positions still get corrected.
                if(wasFailed||!job.cursor.hasNext()||job.updates!=null)job.updates=job.positions.iterator();
            }
            if(queue.isEmpty())it.remove();
        }
    }
    private BuildingExternalEdits(){}
}

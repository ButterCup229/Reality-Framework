package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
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
        final BuildingPendingSet nativePositions=new BuildingPendingSet();
        final BuildingEditChunks chunks;
        Iterator<Map<BlockPos,BlockState>> columns=Collections.emptyIterator();
        Map<BlockPos,BlockState> slice;
        BuildingScene.Recording before,prepared;long revision;boolean failed,committed,bulk;
        Iterator<BlockPos> updates;
        Job(ServerPlayer p,Target target,Cursor cursor){this.editor=p;this.target=target;this.cursor=cursor;this.chunks=new BuildingEditChunks(p.serverLevel());}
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
    static boolean busy(String scene){return jobs.values().stream().flatMap(Collection::stream).anyMatch(j->!j.failed&&j.target.scene.equals(scene));}
    static void cancelUncommitted(ServerPlayer p){var queue=jobs.get(p.getUUID());if(queue!=null)for(var job:queue)if(!job.committed)fail(job);}
    private static Job current(ArrayDeque<Job> queue){
        // Correction packets read the current view and can follow newer edits.
        // Live operations retain their original order, including undo and redo.
        return queue.stream().filter(job->!job.failed).findFirst().orElseGet(queue::peek);
    }
    static com.google.gson.JsonObject status(ServerPlayer p){
        var queue=jobs.get(p.getUUID());if(queue==null||queue.isEmpty())return null;var job=current(queue);var out=new com.google.gson.JsonObject();
        out.addProperty("pending",queue.size());out.addProperty("positions",job.positions.size());out.addProperty("blocking",queue.stream().anyMatch(j->!j.failed));out.addProperty("phase",job.failed?"correcting":job.committed?"applying":job.chunks.waiting()?"loading":"preparing");return out;
    }
    static void clear(){for(var queue:jobs.values())for(var job:queue)job.chunks.close();jobs.clear();}
    static void finishCommittedBeforeStop(){
        // Graceful shutdown may occur between the structural commit and its sliced native updates.
        for(var queue:jobs.values())for(var job:queue)if(job.committed)BuildingSceneService.externalFinishNative(job.prepared,job.positions);
    }
    static void tick(MinecraftServer server){
        long deadline=System.nanoTime()+8_000_000L;
        var participants=new ArrayList<>(jobs.keySet());
        if(participants.isEmpty())return;
        Collections.rotate(participants,-Math.floorMod(server.getTickCount(),participants.size()));
        var ready=new ArrayDeque<>(participants);
        // Spend the shared budget on runnable work, with one step per player per
        // round. Waiting for a chunk yields until the next server tick.
        while(!ready.isEmpty()&&System.nanoTime()<deadline){
            var playerId=ready.removeFirst();var queue=jobs.get(playerId);var job=current(queue);
            var p=server.getPlayerList().getPlayer(playerId);
            if(p==null){if(!job.committed){for(var queued:queue)queued.chunks.close();jobs.remove(playerId);continue;}p=job.editor;}
            boolean again=true;
            try{
                again=advance(p,queue,job);
            }catch(Exception error){
                if(job.committed){
                    RealityMod.LOGGER.error("Axiom edit saved; projection retry required",error);BuildingSceneService.externalInvalidate(job.prepared);queue.remove(job);
                }else{
                    boolean wasFailed=job.failed;
                    if(!job.failed){p.sendSystemMessage(Component.literal("[建筑 · Axiom] 未提交此批修改："+error.getMessage()));RealityMod.LOGGER.warn("Axiom building edit not committed: {}",error.toString());}
                    fail(job);
                    // A broken cursor drains collected positions once. A failed
                    // correction cannot retry forever within this tick's budget.
                    if(wasFailed&&job.updates!=null)queue.remove(job);
                    else if(wasFailed)job.updates=job.positions.iterator();
                }
            }
            if(queue.isEmpty())jobs.remove(playerId);
            else if(again)ready.addLast(playerId);
        }
    }
    private static boolean advance(ServerPlayer player,ArrayDeque<Job> queue,Job job)throws Exception{
        if(job.before==null&&!job.failed){var entry=BuildingSceneService.externalEntry(player,job.target);job.before=entry.draft();job.prepared=job.before;job.revision=entry.revision();}
        if(job.updates!=null){
            var batch=new HashSet<BlockPos>();for(int n=0;n<4096&&job.updates.hasNext();n++)batch.add(job.updates.next());
            BuildingSceneService.externalRefresh(player,job.prepared,batch,job.committed,job.bulk);
            if(!job.updates.hasNext())queue.remove(job);
            return true;
        }
        if(job.slice!=null||job.columns.hasNext())return prepareColumn(player,job);
        if(job.cursor.hasNext()){
            var slice=job.cursor.next();if(slice.size()>4096)throw new IllegalArgumentException("外部编辑分片过大");
            job.positions.addAll(slice.keySet());
            if(job.failed){BuildingSceneService.externalRefresh(player,null,slice.keySet(),false,false);return true;}
            BuildingSceneService.externalValidate(player,job.target,job.prepared,job.revision,slice.keySet());
            var columns=new LinkedHashMap<Long,Map<BlockPos,BlockState>>();
            for(var cell:slice.entrySet())columns.computeIfAbsent(ChunkPos.asLong(cell.getKey()),key->new LinkedHashMap<>()).put(cell.getKey().immutable(),cell.getValue());
            job.columns=columns.values().iterator();
            return !job.columns.hasNext()||prepareColumn(player,job);
        }
        if(!job.failed){
            BuildingSceneService.externalCommit(player,job.target,job.before,job.prepared,job.revision);
            job.committed=true;
            job.bulk=job.positions.size()>4096;
            job.updates=(job.bulk?job.nativePositions:job.positions).iterator();
            // A projection failure cannot discard already committed native work.
            try{BuildingSceneService.externalCommitted(player,job.before,job.prepared,job.bulk,job.positions);}
            catch(RuntimeException error){
                RealityMod.LOGGER.error("Axiom edit saved; viewer refresh will retry while native updates continue",error);
                BuildingSceneService.externalInvalidate(job.before);
                BuildingSceneService.externalInvalidate(job.prepared);
            }
            return false;
        }
        job.updates=job.positions.iterator();
        return true;
    }
    private static boolean prepareColumn(ServerPlayer player,Job job){
        if(job.slice==null)job.slice=job.columns.next();
        // Bounds were checked before requesting the column. While waiting, recheck
        // the session and revision. Prepare rechecks cell permissions after loading.
        if(BuildingSceneService.externalEntry(player,job.target).revision()!=job.revision)throw new IllegalStateException("建筑被其他编辑修改，请重新执行此操作");
        if(!job.chunks.ready(new ChunkPos(job.slice.keySet().iterator().next())))return false;
        try{
            var prepared=BuildingSceneService.externalPrepare(player,job.target,job.prepared,job.revision,job.slice);
            job.prepared=prepared.data();
            job.nativePositions.addAll(prepared.nativePositions());
        }
        finally{job.chunks.close();}
        job.slice=null;
        return true;
    }
    private static void fail(Job job){
        job.failed=true;
        job.chunks.close();
        job.slice=null;
        job.columns=Collections.emptyIterator();
        job.before=null;
        job.prepared=null;
        job.nativePositions.clear();
    }
    private BuildingExternalEdits(){}
}

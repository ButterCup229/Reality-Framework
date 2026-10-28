package com.reality.common.creator.trigger;


import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.trigger.CanvasRegion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Authoritative world queue, never client cache or item-only data. Interrupted EXECUTING rows
 * are retained for inspection instead of blindly replaying an uncertain side effect. */
public final class CanvasDeferredStore {
    public static final int FORMAT=10;
    public static final int MAX_GROUP_SIZE=256;
    public record BlockSource(UUID flow,UUID target,long position){public BlockSource{Objects.requireNonNull(flow);}}
    public record EntitySource(UUID target){}
    /** A delivered potion keeps the original native target, not the thrower's later hand or
     * the next cloud visitor. Missing unloaded targets are not assumed destroyed. */
    public record PotionSource(UUID target,boolean player,boolean destroyed){public PotionSource{Objects.requireNonNull(target);if(player&&destroyed)throw new IllegalArgumentException("玩家离线或重生不等于药剂目标销毁");}}
    /** Absent metadata is legacy/unknown; a present value with no player explicitly means
     * no player participated. This is an isolation identity, never an effect recipient. */
    public record Participant(UUID player){}
    /** Legacy rows deliberately use their own id; coincident timestamps never establish causality. */
    public record Group(UUID pulse,UUID legacy,String source,UUID blueprint,UUID item,UUID actor,String dimension,
                        UUID target,UUID flow,Long position,long due,Participant participant,String itemReference,Boolean rangeInside,Integer sequenceStage,PotionSource potionSource,CanvasChangeOrigins.Trace changeTrace){}
    public record Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,
                       long created,long due,int priority,String signature,boolean destroyed,
                       CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse,Participant participant,String itemReference,Boolean rangeInside,Integer sequenceStage,PotionSource potionSource,CanvasChangeOrigins.Trace changeTrace){
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse,Participant participant,String itemReference,Boolean rangeInside,Integer sequenceStage,PotionSource potionSource){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,sequenceStage,potionSource,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse,Participant participant,String itemReference,Boolean rangeInside,Integer sequenceStage){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,sequenceStage,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse,Participant participant,String itemReference,Boolean rangeInside){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,null,null,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,null,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,null);}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse,Participant participant){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,"");}
        public Task(UUID id,UUID blueprint,UUID program,UUID item,UUID actor,String dimension,long created,long due,int priority,String signature,boolean destroyed,CanvasRegion.Position origin,String status,String error,BlockSource blockSource,EntitySource entitySource,UUID pulse,Participant participant,String itemReference){this(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,null);}
        public Task withRangeInside(Boolean value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,value,sequenceStage,potionSource,changeTrace);}
        public Task withSequenceStage(int value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,value,potionSource,changeTrace);}
        public Task withPotionSource(PotionSource value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,sequenceStage,value,changeTrace);}
        public Task withChangeTrace(CanvasChangeOrigins.Trace value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,sequenceStage,potionSource,value);}
        public boolean sequenceWait(){return sequenceStage!=null;}
        public com.reality.core.creator.trigger.CanvasTriggerMounts mounts(com.reality.core.creator.trigger.CanvasEventProgram program){return sequenceStage==null?program.delay():program.sequence()==null||sequenceStage>=program.sequence().stages().size()?null:program.sequence().stages().get(sequenceStage).cancellation();}
        public boolean expectedInside(String mode){if(rangeInside!=null)return rangeInside;if(mode.equals("events"))throw new IllegalArgumentException("范围组合等待缺少接收时位置，原记录保留");return !mode.equals("leave");}
        public Task{
            Objects.requireNonNull(id);Objects.requireNonNull(blueprint);Objects.requireNonNull(program);Objects.requireNonNull(item);
            // Older rows inherited the public template. A present hash is an immutable private
            // item definition, also retained by block waits after their source block disappears.
            itemReference=itemReference==null?"":itemReference;
            if(!itemReference.isEmpty()&&!itemReference.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("延迟物品配置引用无效");
            if(entitySource!=null&&!itemReference.isEmpty())throw new IllegalArgumentException("生物延迟不能引用物品配置");
            if(dimension==null||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||created<0||due<created||priority==Integer.MIN_VALUE
                    ||signature==null||signature.length()>128||!(sequenceStage==null?Set.of("PENDING","EXECUTING","FAILED"):Set.of("PENDING","READY","CANCELLED","FAILED")).contains(status)||error==null||error.length()>1024)throw new IllegalArgumentException("延迟任务数据无效");
            if(sequenceStage!=null&&(sequenceStage<0||sequenceStage>=31||rangeInside==null||pulse==null))throw new IllegalArgumentException("步骤等待缺少来源步骤或范围基准");
            if(blockSource!=null&&(origin==null||!dimension.equals(origin.dimension())))throw new IllegalArgumentException("方块延迟需要明确的原位置");
            if(entitySource!=null&&(blockSource!=null||origin==null||!dimension.equals(origin.dimension())))throw new IllegalArgumentException("生物延迟需要唯一来源和原位置");
            if(potionSource!=null&&(blockSource!=null||entitySource!=null||origin==null||!dimension.equals(origin.dimension())))throw new IllegalArgumentException("药剂等待需要唯一原物品、实际命中目标和原位置");
            if(participant!=null&&blockSource==null&&entitySource==null)throw new IllegalArgumentException("物品延迟按整件实物排他，不能按参与者拆分");
        }
        public UUID target(){return potionSource!=null?potionSource.target():entitySource!=null?entitySource.target():blockSource==null?null:blockSource.target();}
        public boolean physicalItem(){return blockSource==null&&entitySource==null;}
        /** Old block rows identify their participant through actor. Old entity rows without
         * actor may be automatic or an attack on a player, so they must remain unknown. */
        public Participant waitingParticipant(){
            if(physicalItem())return null;
            if(participant!=null)return participant;
            return blockSource!=null||actor!=null?new Participant(actor):null;
        }
        public Group group(){return new Group(pulse,pulse==null?id:null,potionSource!=null?"potion":physicalItem()?"item":blockSource!=null?"block":"entity",blueprint,item,actor,dimension,target(),blockSource==null?null:blockSource.flow(),blockSource==null?null:blockSource.position(),due,waitingParticipant(),itemReference,rangeInside,sequenceStage,potionSource,changeTrace);}
        public Task withItemReference(String value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,participant,value,rangeInside,sequenceStage,potionSource,changeTrace);}
        public Task withParticipant(UUID value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,pulse,new Participant(value),itemReference,rangeInside,sequenceStage,potionSource,changeTrace);}
        public Task withPulse(UUID value){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,status,error,blockSource,entitySource,value,participant,itemReference,rangeInside,sequenceStage,potionSource,changeTrace);}
        public Task state(String next,String message){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,destroyed,origin,next,message,blockSource,entitySource,pulse,participant,itemReference,rangeInside,sequenceStage,potionSource,changeTrace);}
        public Task withoutItem(){return new Task(id,blueprint,program,item,actor,dimension,created,due,priority,signature,true,origin,status,error,blockSource,entitySource,pulse,participant,itemReference,rangeInside,sequenceStage,potionSource,changeTrace);}
    }
    public record Catalog(int format,List<Task> tasks){public Catalog{if(format<1||format>FORMAT||tasks==null||tasks.size()>4096)throw new IllegalArgumentException("延迟队列版本或容量无效");tasks=List.copyOf(tasks);var ids=new HashSet<UUID>();var groups=new HashMap<Group,Integer>();for(var t:tasks){if(!ids.add(t.id())||format<3&&t.entitySource()!=null||format<4&&t.pulse()!=null||format<5&&t.participant()!=null||format<6&&!t.itemReference().isEmpty()||format<7&&t.rangeInside()!=null||format<8&&t.sequenceWait()||format<9&&t.potionSource()!=null||format<10&&t.changeTrace()!=null)throw new IllegalArgumentException("重复延迟任务或来源版本不符");if(groups.merge(t.group(),1,Integer::sum)>MAX_GROUP_SIZE)throw new IllegalArgumentException("同次延迟事件分支超过安全容量");}}}
    @FunctionalInterface interface AtomicReplacement { void move(Path temporary,Path target)throws IOException; }
    private final Path root,file;
    private final AtomicReplacement replacement;
    private Catalog catalog=new Catalog(FORMAT,List.of());
    public CanvasDeferredStore(Path data)throws IOException{
        this(data,(temporary,target)->Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE));
    }
    CanvasDeferredStore(Path data,AtomicReplacement replacement)throws IOException{
        this.replacement=Objects.requireNonNull(replacement);
        root=data.toAbsolutePath().normalize();file=root.resolve("creator-deferred-events.json");safe();
        if(Files.exists(file)){if(Files.size(file)>4_000_000)throw new IOException("延迟队列过大，原文件保留");try{catalog=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Catalog.class));}catch(RuntimeException e){throw new IOException("延迟队列损坏，禁止覆盖",e);}}
    }
    public Catalog catalog(){return catalog;}
    public record Recovery(UUID task,String token,int branches){}
    public record RecoveryReceipt(int branches,String archive){}
    private record RecoveryArchive(int format,UUID author,long tick,String reason,String token,String notice,List<Task> tasks){}
    private List<Task> recoveryGroup(UUID id){
        var selected=catalog.tasks().stream().filter(t->t.id().equals(id)).findFirst().orElseThrow(()->new IllegalStateException("等待已结束或变化，请重新读取"));
        if(selected.status().equals("CANCELLED"))throw new IllegalStateException("本次等待已取消，保留记录供下一次真实输入清理");
        return catalog.tasks().stream().filter(t->t.group().equals(selected.group())).sorted(Comparator.comparing(t->t.id().toString())).toList();
    }
    private static String recoveryToken(List<Task> group){
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(com.reality.common.creator.schema.CreatorJson.JSON.toJson(group).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    public Recovery recovery(UUID id){var group=recoveryGroup(id);return new Recovery(id,recoveryToken(group),group.size());}
    /** Explicit creator abandonment only. Archive first, compare the whole group, never replay or refund.
     * An archive is an attempt backup, not proof of execution/cancellation after a process crash. */
    public RecoveryReceipt abandon(UUID id,String expected,UUID author,String reason,long tick)throws IOException{
        Objects.requireNonNull(author);if(reason==null||reason.isBlank()||reason.length()>240||tick<0)throw new IllegalArgumentException("请填写 1–240 字的处置原因");
        var before=catalog;var group=recoveryGroup(id);var token=recoveryToken(group);
        if(!token.equals(expected))throw new IllegalStateException("等待状态已变化，未处置；请重新读取后确认");
        safe();var archiveDir=root.resolve("deferred-recovery");var safety=new DefaultRealityPathService();safety.validatePathSafety(archiveDir,root,null);
        long archivedBytes=0;
        if(Files.exists(archiveDir,LinkOption.NOFOLLOW_LINKS)){
            if(!Files.isDirectory(archiveDir,LinkOption.NOFOLLOW_LINKS))throw new IOException("等待处置备份目录无效");
            try(var files=Files.list(archiveDir)){
                var entries=files.limit(1024).toList();if(entries.size()>=1024)throw new IOException("等待处置备份已满；原记录保留，请先归档备份");
                for(var entry:entries){safety.validatePathSafety(entry,root,null);if(!Files.isRegularFile(entry,LinkOption.NOFOLLOW_LINKS))throw new IOException("等待处置备份含非普通文件，原等待保留");archivedBytes=Math.addExact(archivedBytes,Files.size(entry));}
            }
        }
        var archive=archiveDir.resolve(UUID.randomUUID()+".json");safety.validatePathSafety(archive,root,null);Files.createDirectories(archiveDir);
        var backup=new RecoveryArchive(1,author,tick,reason,token,"处置前原始记录；是否成功以当前队列及回执为准，禁止自动重放或退款",group);
        var bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(backup).getBytes(StandardCharsets.UTF_8);if(bytes.length>4_000_000)throw new IOException("处置备份超过容量，原等待保留");
        if(archivedBytes+bytes.length>64_000_000)throw new IOException("等待处置备份总量已满；原等待保留，请先归档备份");
        // Force the audit bytes before removing active output rows.
        try(var channel=java.nio.channels.FileChannel.open(archive,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            var buffer=java.nio.ByteBuffer.wrap(bytes);while(buffer.hasRemaining())channel.write(buffer);channel.force(true);
        }
        var ids=new HashSet<UUID>();group.forEach(t->ids.add(t.id()));var after=new ArrayList<Task>();
        for(var task:before.tasks())if(!ids.contains(task.id()))after.add(task);
        else if(task.sequenceWait())after.add(task.state("CANCELLED","创作者放弃本次等待；已生效输出不撤回，已扣储量不退款"));
        replace(before,after);
        return new RecoveryReceipt(group.size(),"deferred-recovery/"+archive.getFileName());
    }
    public void replace(Catalog expected,List<Task> tasks)throws IOException{
        if(catalog!=expected)throw new IllegalStateException("延迟队列已变化");var next=new Catalog(FORMAT,tasks);if(catalog.equals(next))return;
        String json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next);if(json.getBytes(StandardCharsets.UTF_8).length>4_000_000)throw new IOException("延迟队列超过容量");
        safe();Files.createDirectories(root);
        if(catalog.format()<FORMAT&&Files.exists(file)){var backup=root.resolve("creator-deferred-events.v"+catalog.format()+"."+UUID.randomUUID()+".backup");new DefaultRealityPathService().validatePathSafety(backup,root,null);Files.copy(file,backup);}
        var tmp=Files.createTempFile(root,"creator-deferred-",".tmp");
        IOException failure=null;boolean committed=false;
        try{Files.writeString(tmp,json,StandardCharsets.UTF_8);replaceAtomically(tmp);catalog=next;committed=true;}
        catch(IOException error){failure=error;throw error;}
        finally{try{Files.deleteIfExists(tmp);}catch(IOException cleanup){if(failure!=null)failure.addSuppressed(cleanup);else if(!committed)throw cleanup;else System.getLogger(CanvasDeferredStore.class.getName()).log(System.Logger.Level.WARNING,"Queue committed; temporary-file cleanup failed",cleanup);}}
    }
    /** Windows scanners may briefly hold the destination. Retry only the same prepared rename,
     * never task execution or a non-atomic overwrite; at most 2 + 4 + 8 ms requested waiting. */
    private void replaceAtomically(Path temporary)throws IOException{
        for(int attempt=0;;attempt++)try{replacement.move(temporary,file);return;}
        catch(AccessDeniedException denied){
            if(attempt>=3||!Files.isRegularFile(temporary,LinkOption.NOFOLLOW_LINKS))throw denied;
            if(Thread.currentThread().isInterrupted())throw interrupted(denied);
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L<<attempt));
            if(Thread.currentThread().isInterrupted())throw interrupted(denied);
        }
    }
    private static java.io.InterruptedIOException interrupted(AccessDeniedException cause){
        var error=new java.io.InterruptedIOException("延迟队列原子保存重试已中断");error.initCause(cause);return error;
    }
    private void safe()throws IOException{new DefaultRealityPathService().validatePathSafety(file,root,null);if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)))throw new IOException("延迟队列不是普通文件，禁止覆盖");}
}

package com.reality.common.creator.building;


import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Server-owned immutable snapshots; coalesced autosaves use one bounded IO worker. */
public final class BuildingSceneStore implements AutoCloseable {
    public record Entry(long revision,BuildingScene.Recording draft,BuildingScene.Recording published,boolean enabled,String lastCopyId,BuildingScene.Recording playing){
        public Entry(long revision,BuildingScene.Recording draft,BuildingScene.Recording published,boolean enabled,String lastCopyId){this(revision,draft,published,enabled,lastCopyId,null);}
        public Entry(long revision,BuildingScene.Recording draft,BuildingScene.Recording published,boolean enabled){this(revision,draft,published,enabled,null);}
        public Entry {if(lastCopyId!=null)UUID.fromString(lastCopyId);if(revision<1||draft==null||published!=null&&!draft.config().id().equals(published.config().id()))throw new IllegalArgumentException("建筑记录版本或身份无效");if(playing!=null&&(published==null||!playing.config().equals(published.config())))throw new IllegalArgumentException("游玩修改与制作基准不匹配");}
        public BuildingScene.Recording active(){return playing==null?published:playing;}
    }
    @FunctionalInterface interface WriteHook {void beforeWrite(Entry entry)throws IOException;}
    private record Written(List<Entry> entries,IOException error){}
    private final Path directory;
    private final BuildingSceneStorage disk;
    private final Map<String,Entry> entries=new LinkedHashMap<>();
    private final Set<String> dirty=new LinkedHashSet<>();
    private final ExecutorService io=Executors.newSingleThreadExecutor(task->{var thread=new Thread(task,"Reality-building-save");thread.setDaemon(true);thread.setPriority(Thread.NORM_PRIORITY-1);return thread;});
    private final WriteHook hook;
    private Future<Written> saving;
    private Future<Boolean> preparing;
    private final java.util.function.LongSupplier nanoTime;
    private volatile long preparationNotBefore;
    private static final long PREPARE_QUIET_NANOS=TimeUnit.SECONDS.toNanos(5);
    private static final System.Logger LOG=System.getLogger(BuildingSceneStore.class.getName());
    private record Publication(Entry entry,Future<?> saved){}
    private final Map<String,Publication> publications=new LinkedHashMap<>();
    private boolean closed;
    public BuildingSceneStore(Path data)throws IOException{this(data,entry->{});}
    public static BuildingSceneStore open(Path data,BuildingSceneStorage.Factory storage)throws IOException{var result=new BuildingSceneStore(data,entry->{},storage);result.readEntries();return result;}
    BuildingSceneStore(Path data,WriteHook hook)throws IOException{
        this(data,hook,BuildingSceneDisk::new);readEntries();
    }
    private BuildingSceneStore(Path data,WriteHook hook,BuildingSceneStorage.Factory storage){
        this(data,hook,storage,System::nanoTime);
    }
    BuildingSceneStore(Path data,WriteHook hook,BuildingSceneStorage.Factory storage,java.util.function.LongSupplier nanoTime){
        this.hook=hook;this.nanoTime=nanoTime;directory=data.toAbsolutePath().normalize().resolve("building-scenes");disk=storage.open(directory);
        preparationNotBefore=nanoTime.getAsLong()+PREPARE_QUIET_NANOS;
    }
    private void readEntries()throws IOException{
        try{safe();if(!Files.exists(directory))return;
        try(var files=Files.newDirectoryStream(directory,"*.json")){for(var file:files){checkLoadingInterrupted();if(entries.size()>=BuildingScene.MAX_SCENES||Files.isSymbolicLink(file))throw new IOException("建筑数量过多或路径不安全；原文件保留");try{var e=disk.read(file);if(!file.getFileName().toString().equals(e.draft.config().id()+".json"))throw new IllegalArgumentException("建筑文件身份不符");if(e.published()!=null&&e.draft().equals(e.published()))e=new Entry(e.revision(),e.draft(),e.draft(),e.enabled(),e.lastCopyId(),e.playing());entries.put(e.draft.config().id(),e);if(disk.needsMigration(e.draft.config().id()))dirty.add(e.draft.config().id());}catch(OutOfMemoryError error){throw loadError(file,error);}catch(IOException|RuntimeException error){throw loadError(file,error);}}}}
        catch(IOException|RuntimeException|Error error){entries.clear();io.shutdown();throw error;}
    }
    /** Uses the store's existing single IO lane. Until poll transfers ownership,
     * no caller can observe a partial catalog or save an empty placeholder over it. */
    public static Loading loadAsync(Path data){return loadAsync(data,()->{});}
    public static Loading loadAsync(Path data,BuildingSceneStorage.Factory storage){return new Loading(new BuildingSceneStore(data,entry->{},storage),()->{});}
    @FunctionalInterface interface LoadHook {void beforeRead()throws IOException;}
    static Loading loadAsync(Path data,LoadHook hook){return new Loading(new BuildingSceneStore(data,entry->{},BuildingSceneDisk::new),hook);}
    static void checkLoadingInterrupted()throws IOException{
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("建筑后台读取已取消；原文件保留");
    }
    /** Owned by one server lifecycle. Poll never waits; close discards a pending
     * result without flushing or waiting for disk IO. A transferred store is
     * closed separately by its new owner using the normal durability barrier. */
    public static final class Loading implements AutoCloseable {
        private final BuildingSceneStore candidate;
        private final Future<BuildingSceneStore> result;
        private boolean released;
        private Loading(BuildingSceneStore candidate,LoadHook hook){
            this.candidate=candidate;
            result=candidate.io.submit(()->{
                try{hook.beforeRead();checkLoadingInterrupted();candidate.readEntries();checkLoadingInterrupted();return candidate;}
                catch(IOException|RuntimeException|Error error){candidate.io.shutdown();throw error;}
            });
        }
        public BuildingSceneStore poll()throws IOException{
            if(released||!result.isDone())return null;
            try{var store=await(result);released=true;return store;}
            catch(IOException|RuntimeException error){close();throw error;}
        }
        @Override public void close(){
            if(released)return;released=true;result.cancel(true);candidate.io.shutdownNow();
        }
    }
    private static IOException loadError(Path file,Throwable error){
        for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof OutOfMemoryError)return new IOException("读取建筑记录时内存不足（不代表文件损坏），原文件保留："+file,error);
        return new IOException("建筑记录读取失败，原文件保留："+file+"；"+error.getMessage(),error);
    }
    public Collection<Entry> all(){return List.copyOf(entries.values());}
    public Entry get(String id){return entries.get(id);}
    public boolean hasPendingWrites(){return saving!=null||!dirty.isEmpty()||!publications.isEmpty();}
    /** Freeze just this scene while the IO worker durably writes its exact publication. */
    public void publishAsync(BuildingScene.Recording draft,long expected){
        var old=Objects.requireNonNull(check(draft.config().id(),expected));String id=draft.config().id();var next=new Entry(expected+1,draft,draft,true,old.lastCopyId(),playAfter(old,draft));
        publications.put(id,new Publication(next,io.submit(()->{write(next,true);return null;})));
    }
    public boolean publicationPending(String id){return publications.containsKey(id);}
    /** Durable user operations share the bounded per-scene lane; the server only polls completion. */
    public void removeAsync(String id,long expected){
        Objects.requireNonNull(check(id,expected));publications.put(id,new Publication(null,io.submit(()->{safe();disk.removeManifest(id);io.submit(()->disk.removeUnusedSlices(id));return null;})));
    }
    public void replaceAsync(String id,long expected,BuildingScene.Recording draft,BuildingScene.Recording published,boolean enabled){
        var old=Objects.requireNonNull(check(id,expected));var next=new Entry(expected+1,draft,published,enabled,old.lastCopyId(),playAfter(old,published));publications.put(id,new Publication(next,io.submit(()->{write(next);return null;})));
    }
    /** Called on the owning server thread. Publication is not visible until its manifest commits. */
    public boolean finishPublication(String id)throws IOException{
        var job=publications.get(id);if(job==null)return true;if(!job.saved.isDone())return false;
        publications.remove(id);await(job.saved);if(job.entry==null)entries.remove(id);else entries.put(id,job.entry);dirty.remove(id);return true;
    }
    public Entry save(BuildingScene.Recording draft,long expected)throws IOException{var old=check(draft.config().id(),expected);return commit(new Entry(expected+1,draft,old==null?null:old.published,old!=null&&old.enabled,old==null?null:old.lastCopyId,old==null?null:old.playing));}
    public Entry publish(String id,long expected)throws IOException{var old=Objects.requireNonNull(check(id,expected),"请先录制建筑");return commit(new Entry(expected+1,old.draft,old.draft,true,old.lastCopyId,playAfter(old,old.draft)),true);}
    public Entry publish(BuildingScene.Recording draft,long expected)throws IOException{var old=check(draft.config().id(),expected);return commit(new Entry(expected+1,draft,draft,true,old==null?null:old.lastCopyId,playAfter(old,draft)),true);}
    /** No IO, serialization, cell iteration or unbounded executor queue on the editing path. */
    public Entry record(BuildingScene.Recording draft,long expected){var old=check(draft.config().id(),expected);if(old!=null&&old.draft==draft)return old;if(old==null&&entries.size()>=BuildingScene.MAX_SCENES)throw new IllegalArgumentException("建筑数量超过 64");var next=new Entry(expected+1,draft,old==null?null:old.published,old!=null&&old.enabled,old==null?null:old.lastCopyId,old==null?null:old.playing);entries.put(draft.config().id(),next);dirty.add(draft.config().id());return next;}
    /** Buildings are live after application. Keep the run switch, never silently apply a new scene. */
    public Entry recordLive(BuildingScene.Recording draft,long expected){
        var old=check(draft.config().id(),expected);if(old==null||old.published()==null)return record(draft,expected);
        if(old.draft()==draft&&old.published()==draft)return old;
        var next=new Entry(expected+1,draft,draft,old.enabled(),old.lastCopyId(),BuildingPlayChanges.rebase(old.published(),old.playing(),draft));entries.put(draft.config().id(),next);dirty.add(draft.config().id());return next;
    }
    /** Gameplay writes do not change draft/published source. Storage shares every
     * unchanged slice with its PAK base and persists only changed MCA contents. */
    public Entry recordPlay(String id,long expected,BuildingScene.Recording data){
        var old=Objects.requireNonNull(check(id,expected));if(old.published()==null||!old.enabled())throw new IllegalStateException("建筑未启用");
        if(data==old.active())return old;
        var next=new Entry(expected+1,old.draft(),old.published(),old.enabled(),old.lastCopyId(),data);entries.put(id,next);dirty.add(id);return next;
    }
    public Entry restorePlay(String id,long expected,String card){
        var old=Objects.requireNonNull(check(id,expected));if(old.published()==null)throw new IllegalStateException("建筑未应用");
        var restored=BuildingPlayChanges.restore(old.published(),old.playing(),card);if(restored==old.playing())return old;
        var next=new Entry(expected+1,old.draft(),old.published(),old.enabled(),old.lastCopyId(),restored);entries.put(id,next);dirty.add(id);return next;
    }
    /** Commit a reset through the same durable publication lane. The old active
     * view remains visible until finishPublication succeeds; failure preserves it. */
    public void restorePlayAsync(String id,long expected,String card){
        var old=Objects.requireNonNull(check(id,expected));if(old.published()==null)throw new IllegalStateException("建筑未应用");
        var restored=BuildingPlayChanges.restore(old.published(),old.playing(),card);
        var next=restored==old.playing()?old:new Entry(expected+1,old.draft(),old.published(),old.enabled(),old.lastCopyId(),restored);
        publications.put(id,new Publication(next,io.submit(()->{write(next);return null;})));
    }
    public Entry withdraw(String id,long expected)throws IOException{var old=Objects.requireNonNull(check(id,expected));return commit(new Entry(expected+1,old.draft(),null,false,old.lastCopyId()));}
    public Entry saveCopy(BuildingScene.Recording draft,long expected,String copyId)throws IOException{UUID.fromString(copyId);var old=check(draft.config().id(),expected);return commit(new Entry(expected+1,draft,old==null?null:old.published,old!=null&&old.enabled,copyId,old==null?null:old.playing));}
    public Entry replace(String id,long expected,BuildingScene.Recording draft,BuildingScene.Recording published,boolean enabled)throws IOException{var old=Objects.requireNonNull(check(id,expected));return commit(new Entry(expected+1,draft,published,enabled,old.lastCopyId,playAfter(old,published)));}
    public void remove(String id,long expected)throws IOException{
        if(check(id,expected)==null)return;awaitSave();
        await(io.submit(()->{safe();disk.removeManifest(id);io.submit(()->disk.removeUnusedSlices(id));return null;}));
        entries.remove(id);dirty.remove(id);imported.remove(id);
    }
    /** Poll completion on the owning server thread. A stale completion cannot clear newer edits. */
    public void pollSaves()throws IOException{pollSaves(true);}
    private void pollSaves(boolean startImportedPack)throws IOException{
        if(preparing!=null&&preparing.isDone()){
            var completedPreparation=preparing;preparing=null;
            try{await(completedPreparation);}
            catch(IOException failure){
                // A failed derived pack is not a failed edit. The MCA manifest is
                // already durable; keep editing and retry after a bounded delay.
                preparationNotBefore=nanoTime.getAsLong()+TimeUnit.SECONDS.toNanos(30);
                LOG.log(System.Logger.Level.WARNING,"Building PAK preparation failed; committed MCA retained, retry scheduled",failure);
            }
        }
        if(saving==null||!saving.isDone())return;var completed=saving;saving=null;var result=await(completed);
        boolean importSaved=false;
        for(var entry:result.entries){
            String id=entry.draft.config().id();
            if(entries.get(id)!=entry)continue;
            dirty.remove(id);
            if(Objects.equals(imported.remove(id),entry.revision()))importSaved=true;
        }
        if(importSaved)preparationNotBefore=nanoTime.getAsLong();
        if(result.error!=null)throw result.error;
        // A completed import can start its derived work on this tick. A blocking flush must never start a new worker.
        if(importSaved && startImportedPack && dirty.isEmpty())startPreparationIfDue();
    }
    private void startPreparationIfDue(){
        if(preparing==null && publications.isEmpty() && nanoTime.getAsLong()-preparationNotBefore>=0){
            preparationNotBefore=nanoTime.getAsLong()+PREPARE_QUIET_NANOS;
            preparing=io.submit(disk::preparePending);
        }
    }
    // Set on the server owner only. Start cooking a completed import as soon as its
    // matching MCA commit is durable; ordinary edits still share the quiet window.
    private final Map<String,Long> imported=new HashMap<>();
    public void prepareAfterImport(Entry entry){
        String id=entry.draft().config().id();
        if(entries.get(id)==entry && dirty.contains(id))imported.put(id,entry.revision());
    }
    /** At most one snapshot batch is in flight; later edits coalesce in entries/dirty. */
    public void flushAsync()throws IOException{
        flushAsync(true);
    }
    private void flushAsync(boolean prepareIfIdle)throws IOException{
        open();pollSaves(prepareIfIdle);if(saving!=null)return;
        if(dirty.isEmpty()){
            if(prepareIfIdle)startPreparationIfDue();
            return;
        }
        var batch=dirty.stream().filter(id->!publications.containsKey(id)).map(entries::get).toList();if(batch.isEmpty())return;
        saving=io.submit(()->{var saved=new ArrayList<Entry>();try{for(var entry:batch){write(entry);saved.add(entry);}return new Written(saved,null);}catch(Exception error){return new Written(saved,error instanceof IOException e?e:new IOException("建筑后台保存失败",error));}});
    }
    /** Explicit durability barrier for shutdown and tests, never the periodic tick/read path. */
    public void flush()throws IOException{open();cancelPreparation();awaitSave();for(var id:new ArrayList<>(publications.keySet())){var job=publications.get(id);try{await(job.saved);}finally{finishPublication(id);}}flushAsync(false);awaitSave();await(io.submit(()->null));}
    private void awaitSave()throws IOException{if(saving!=null){await(saving);pollSaves(false);}}
    public Entry enable(String id,long expected,boolean enabled)throws IOException{var old=Objects.requireNonNull(check(id,expected),"建筑不存在");if(enabled&&old.published==null)throw new IllegalArgumentException("请先上传建筑");return commit(new Entry(expected+1,old.draft,old.published,enabled,old.lastCopyId,old.playing));}
    private static BuildingScene.Recording playAfter(Entry old,BuildingScene.Recording next){return old==null?null:BuildingPlayChanges.rebase(old.published(),old.playing(),next);}
    private Entry check(String id,long expected){open();UUID.fromString(id);if(publications.containsKey(id))throw new IllegalStateException("此建筑正在提交操作，请等待完成后再修改");var old=entries.get(id);if((old==null?0:old.revision)!=expected)throw new IllegalStateException("建筑记录已经变化，请读取最新记录后重试");cancelPreparation();return old;}
    private Entry commit(Entry entry)throws IOException{return commit(entry,false);}
    private Entry commit(Entry entry,boolean baseline)throws IOException{
        open();String id=entry.draft.config().id();if(!entries.containsKey(id)&&entries.size()>=BuildingScene.MAX_SCENES)throw new IllegalArgumentException("建筑数量超过 64");
        awaitSave();await(io.submit(()->{write(entry,baseline);return null;}));entries.put(id,entry);dirty.remove(id);return entry;
    }
    private void write(Entry entry)throws IOException{write(entry,false);}
    private void write(Entry entry,boolean baseline)throws IOException{
        hook.beforeWrite(entry);safe();Files.createDirectories(directory);if(baseline)disk.writeBaseline(entry);else disk.write(entry);
        preparationNotBefore=nanoTime.getAsLong()+PREPARE_QUIET_NANOS;
    }
    BuildingSceneDisk.Stats lastWrite(){if(disk instanceof BuildingSceneDisk legacy)return legacy.lastWrite();throw new IllegalStateException("Legacy slice statistics are not hybrid IO statistics");}
    private static <T>T await(Future<T> task)throws IOException{try{return task.get();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("等待建筑保存被中断",e);}catch(ExecutionException e){throw e.getCause() instanceof IOException io?io:new IOException("建筑保存失败",e.getCause());}}
    private void open(){if(closed)throw new IllegalStateException("建筑存储已关闭");}
    private void cancelPreparation(){if(preparing!=null&&!preparing.isDone()){preparing.cancel(true);preparing=null;}preparationNotBefore=nanoTime.getAsLong()+PREPARE_QUIET_NANOS;}
    @Override public void close()throws IOException{if(closed)return;cancelPreparation();try{flush();}finally{closed=true;io.shutdown();}}
    private void safe()throws IOException{com.reality.common.path.SafePathAncestors.validateRealAncestors(directory);if(Files.exists(directory)&&!Files.isDirectory(directory))throw new IOException("建筑记录目录不可用");}
}

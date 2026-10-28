package com.reality.common.container;

import com.google.gson.*;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.container.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;

/** One atomic file per physical instance, including every historical player/branch inventory.
 * Never enumerate current templates to find old inventories. No client cache is authoritative.
 * PENDING is deliberately not replayed automatically: world entities and external JSON do not
 * share a crash-atomic transaction. The retained journal is recoverable evidence, not fresh loot. */
public final class CanvasContainerStore {
    public enum Status { OPEN, PENDING, SETTLED }
    public record Inventory(UUID branch,UUID player,List<ContainerItem> items) {
        public Inventory { Objects.requireNonNull(branch);Objects.requireNonNull(player);items=List.copyOf(items);
            var slots=new HashSet<Integer>();for(var item:items)if(item.slot()>=27||!slots.add(item.slot()))throw new IllegalArgumentException("Invalid inventory slot"); }
        public String key(){return branch+"@"+player;}
    }
    public record Snapshot(int format,UUID instance,ContainerLocation location,Status status,List<Inventory> inventories) {
        public Snapshot {if(format!=1)throw new IllegalArgumentException("Unsupported canvas inventory version");Objects.requireNonNull(instance);Objects.requireNonNull(location);Objects.requireNonNull(status);
            inventories=List.copyOf(inventories);var keys=new HashSet<String>();for(var inv:inventories)if(!keys.add(inv.key()))throw new IllegalArgumentException("Duplicate inventory"); }
    }
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private final Path root;
    // Clean read-through LRU. No dirty data can be evicted. Idle menus do no file I/O.
    private final Map<UUID,Snapshot> cache=new LinkedHashMap<>(32,.75f,true);
    private long writes;
    public CanvasContainerStore(Path data){root=data.toAbsolutePath().normalize().resolve("canvas-containers");}
    public synchronized long writes(){return writes;}
    public synchronized Optional<Snapshot> find(UUID id)throws IOException{
        Objects.requireNonNull(id);if(cache.containsKey(id))return Optional.of(cache.get(id));var file=path(id);
        if(!Files.exists(file))return Optional.empty();
        try{
            var state=Objects.requireNonNull(JSON.fromJson(Files.readString(file),Snapshot.class));
            if(!state.instance().equals(id))throw new IllegalArgumentException("Inventory instance mismatch");remember(state);return Optional.of(state);
        }catch(RuntimeException error){throw new IOException("容器库存无法读取，保留原文件: "+file,error);}
    }
    public synchronized Snapshot claim(UUID id,ContainerLocation location)throws IOException{
        var existing=find(id);if(existing.isPresent()){requireOwner(existing.get(),location);return existing.get();}
        return write(new Snapshot(1,id,location,Status.OPEN,List.of()));
    }
    private static void requireOwner(Snapshot state,ContainerLocation location){
        if(!state.location().equals(location))throw new IllegalStateException("库存身份属于另一个物理位置");
        if(state.status()!=Status.OPEN)throw new IllegalStateException("该库存已经结算或等待人工恢复，不能重新打开");
    }
    public synchronized Inventory open(UUID id,ContainerLocation location,UUID branch,UUID player,Supplier<List<ContainerItem>> seed)throws IOException{
        var state=claim(id,location);var key=branch+"@"+player;
        for(var inv:state.inventories())if(inv.key().equals(key))return inv;
        var next=new Inventory(branch,player,seed.get());var all=new ArrayList<>(state.inventories());all.add(next);
        write(new Snapshot(1,id,location,Status.OPEN,all));return next;
    }
    public synchronized Inventory update(UUID id,ContainerLocation location,Inventory expected,List<ContainerItem> items)throws IOException{
        var state=find(id).orElseThrow(()->new IllegalStateException("Inventory missing"));requireOwner(state,location);
        var all=new ArrayList<>(state.inventories());int index=-1;
        for(int i=0;i<all.size();i++)if(all.get(i).key().equals(expected.key())){index=i;break;}
        if(index<0||!all.get(index).equals(expected))throw new IllegalStateException("库存已经变化，拒绝旧菜单覆盖");
        var next=new Inventory(expected.branch(),expected.player(),items);if(next.equals(expected))return expected;
        all.set(index,next);write(new Snapshot(1,id,location,Status.OPEN,all));return next;
    }
    public synchronized Snapshot prepareDrain(UUID id,ContainerLocation location)throws IOException{
        var state=find(id).orElseThrow(()->new IllegalStateException("Inventory missing"));requireOwner(state,location);
        return write(new Snapshot(1,id,location,Status.PENDING,state.inventories()));
    }
    public synchronized void finishDrain(Snapshot pending)throws IOException{
        if(pending.status()!=Status.PENDING||!find(pending.instance()).orElseThrow().equals(pending))throw new IllegalStateException("Drain journal changed");
        write(new Snapshot(1,pending.instance(),pending.location(),Status.SETTLED,List.of()));
    }
    private Snapshot write(Snapshot next)throws IOException{
        var file=path(next.instance());Files.createDirectories(root);var tmp=Files.createTempFile(root,"inventory-",".tmp");
        try{
            Files.writeString(tmp,JSON.toJson(next));
            // Do not silently downgrade the inventory transaction to a non-atomic replacement.
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            writes++;remember(next);return next;
        }finally{Files.deleteIfExists(tmp);}
    }
    private Path path(UUID id)throws IOException{
        var file=root.resolve(id+".json");new DefaultRealityPathService().validatePathSafety(file,root,null);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||!root.toRealPath().startsWith(root.getParent().toRealPath())))throw new IOException("Unsafe inventory directory");
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(file)))throw new IOException("Unsafe inventory path");
        return file;
    }
    private void remember(Snapshot state){cache.put(state.instance(),state);while(cache.size()>64)cache.remove(cache.keySet().iterator().next());}
}

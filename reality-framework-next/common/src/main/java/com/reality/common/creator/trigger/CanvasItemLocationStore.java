package com.reality.common.creator.trigger;


import com.reality.common.path.DefaultRealityPathService;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** World-private hints, not ownership proof. Only complete, live container observations may
 * remove a previous hint. Loading and identical observations do not write anything. */
public final class CanvasItemLocationStore {
    public static final int FORMAT=2,MAX_BYTES=4_000_000,MAX_LOCATIONS=2048,MAX_REFERENCES=32768;
    public record EntityAddress(UUID id,String type){
        public EntityAddress {if(id==null||type==null||!Set.of("minecraft:chest_minecart","minecraft:hopper_minecart","minecraft:chest_boat").contains(type))throw new IllegalArgumentException("移动容器身份或原版类型无效");}
    }
    /** Block coordinates and a moving entity UUID are mutually exclusive address kinds.
     * Entity position is deliberately not stored: ordinary movement must not rewrite hints. */
    public record Location(String dimension,long position,String blockEntity,EntityAddress entity) {
        public Location(String dimension,long position,String blockEntity){this(dimension,position,blockEntity,null);}
        public Location(String dimension,UUID identity,String type){this(dimension,0,null,new EntityAddress(identity,type));}
        public Location {
            if(dimension==null||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||dimension.length()>256
                    ||(entity==null?(blockEntity==null||!blockEntity.matches("minecraft:[a-z0-9_./-]+")||blockEntity.length()>256):blockEntity!=null||position!=0))
                throw new IllegalArgumentException("延迟物品容器位置无效或不是原版容器");
        }
    }
    public record Entry(Location location,Set<UUID> items) {
        public Entry { Objects.requireNonNull(location);items=Set.copyOf(items);if(items.isEmpty()||items.size()>4096)throw new IllegalArgumentException("延迟容器身份列表无效"); }
    }
    public record Catalog(int format,List<Entry> entries) {
        public Catalog {
            entries=List.copyOf(entries);
            if(format<1||format>FORMAT||entries.size()>MAX_LOCATIONS||format<2&&entries.stream().anyMatch(e->e.location().entity()!=null))throw new IllegalArgumentException("延迟容器索引版本或容量无效");
            var positions=new HashSet<Location>();int references=0;
            for(var entry:entries){if(!positions.add(entry.location()))throw new IllegalArgumentException("重复的延迟容器位置");references+=entry.items().size();}
            if(references>MAX_REFERENCES)throw new IllegalArgumentException("延迟容器索引引用过多");
        }
    }
    @FunctionalInterface interface Replacement { void move(Path from,Path to)throws IOException; }
    private final Path root,file;
    private final Replacement replacement;
    private Catalog catalog=new Catalog(FORMAT,List.of());
    public CanvasItemLocationStore(Path data)throws IOException {
        this(data,(from,to)->Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING));
    }
    CanvasItemLocationStore(Path data,Replacement replacement)throws IOException {
        this.replacement=Objects.requireNonNull(replacement);root=data.toAbsolutePath().normalize();
        file=root.resolve("creator-deferred-item-locations.json");safe(file);
        if(!Files.exists(file))return;
        if(Files.size(file)>MAX_BYTES)throw new IOException("延迟容器索引过大，原件保留");
        try(var input=Files.newInputStream(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=input.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("延迟容器索引过大");
            try{catalog=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(),Catalog.class));}
            catch(RuntimeException error){throw new IOException("延迟容器索引损坏，未重建或借用其他原件",error);}
        }
    }
    public synchronized Catalog catalog(){return catalog;}
    public synchronized Map<Location,Set<UUID>> locations(Set<UUID> wanted) {
        var result=new LinkedHashMap<Location,Set<UUID>>();
        for(var entry:catalog.entries()){var ids=new HashSet<>(entry.items());ids.retainAll(wanted);if(!ids.isEmpty())result.put(entry.location(),Set.copyOf(ids));}
        return Collections.unmodifiableMap(result);
    }
    /** Unloaded/unread containers are absent from observations and keep their hints. */
    public synchronized void reconcile(Set<UUID> retained,Set<UUID> observedIds,Map<Location,Set<UUID>> observations)throws IOException {
        var next=new LinkedHashMap<Location,Set<UUID>>();
        for(var entry:catalog.entries()) {
            var ids=new HashSet<>(entry.items());ids.retainAll(retained);
            if(observations.containsKey(entry.location()))ids.removeAll(observedIds);
            next.put(entry.location(),ids);
        }
        observations.forEach((location,found)->{var ids=new HashSet<>(found);ids.retainAll(observedIds);ids.retainAll(retained);next.computeIfAbsent(location,ignored->new HashSet<>()).addAll(ids);});
        var entries=new ArrayList<Entry>();next.forEach((location,ids)->{if(!ids.isEmpty())entries.add(new Entry(location,ids));});
        entries.sort(Comparator.comparing((Entry e)->e.location().dimension()).thenComparingLong(e->e.location().position()).thenComparing(e->e.location().entity()==null?e.location().blockEntity():e.location().entity().type()).thenComparing(e->e.location().entity()==null?"":e.location().entity().id().toString()));
        // A format-1 read or unchanged observation is not permission to migrate a file.
        if(entries.equals(catalog.entries()))return;var updated=new Catalog(FORMAT,entries);
        byte[] bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(updated).getBytes(StandardCharsets.UTF_8);
        if(bytes.length>MAX_BYTES)throw new IOException("延迟容器索引超出保存容量，原件保留");
        safe(file);Files.createDirectories(root);safe(file);
        if(catalog.format()<FORMAT&&Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            var backup=Files.createTempFile(root,"deferred-locations-v"+catalog.format()+"-",".backup");safe(backup);
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        }
        var temporary=Files.createTempFile(root,"deferred-locations-",".tmp");IOException failure=null;
        try {
            try(var output=FileChannel.open(temporary,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)) {
                var buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())output.write(buffer);output.force(true);
            }
            safe(temporary);safe(file);replace(temporary);catalog=updated;
        }catch(IOException error){failure=error;throw error;}
        finally{try{Files.deleteIfExists(temporary);}catch(IOException error){if(failure!=null)failure.addSuppressed(error);else throw error;}}
    }
    private void replace(Path temporary)throws IOException {
        for(int attempt=0;;attempt++)try{replacement.move(temporary,file);return;}
        catch(AccessDeniedException error){
            if(attempt>=3||!Files.isRegularFile(temporary,LinkOption.NOFOLLOW_LINKS))throw error;
            if(Thread.currentThread().isInterrupted())throw interrupted(error);
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2L<<attempt));
            if(Thread.currentThread().isInterrupted())throw interrupted(error);
        }
    }
    private static java.io.InterruptedIOException interrupted(Exception cause){var e=new java.io.InterruptedIOException("延迟容器索引保存中断");e.initCause(cause);return e;}
    private void safe(Path target)throws IOException {
        com.reality.common.path.SafePathAncestors.validateRealAncestors(target);new DefaultRealityPathService().validatePathSafety(target,root,null);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("延迟容器目录不安全");
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))throw new IOException("延迟容器路径不是普通文件，原件保留");
    }
}

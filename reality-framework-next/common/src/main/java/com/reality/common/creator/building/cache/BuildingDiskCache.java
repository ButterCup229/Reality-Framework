package com.reality.common.creator.building.cache;

import com.reality.common.diagnostics.PipelineMetrics;
import static com.reality.common.diagnostics.PipelineMetrics.Stage.*;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import com.reality.common.creator.building.storage.BuildingPreparedPak;

/** Own hash-named blobs only. Unlimited disk size; explicit server-approved cleanup, no recursive deletion. */
public final class BuildingDiskCache {
    private static final int INDEXED_MAGIC = 0x52464431;
    private static final int INDEXED_HEADER = 12;
    private static final int COMPILED_V1 = 0x52464c31;
    /** Owned bytes. The content hash always addresses content alone, never this local wrapper. */
    public record Entry(byte[] content, byte[] heightIndex,byte[] compiled) {}
    // Accept the former optional sky-index envelope without using or rewriting its light data.
    private static final int LEGACY_SKY_METADATA_BYTES = 512;
    private static final int MAX_STORED_BYTES = 2*BuildingCacheBlob.MAX_COMPRESSED + 160
            + BuildingSliceHeights.ENCODED_BYTES + LEGACY_SKY_METADATA_BYTES;
    private boolean nativeReads = System.getProperty("os.name","").startsWith("Windows");
    private final Path root;
    public BuildingDiskCache(Path trustedRoot,String endpoint,String world)throws IOException{
        if(!BuildingCacheBlob.validHash(endpoint)||!BuildingCacheBlob.validHash(world))throw new IOException("Invalid cache namespace");
        Path base=trustedRoot.toAbsolutePath().normalize();checkAncestors(base);Files.createDirectories(base);checkAncestors(base);
        root=base.resolve(endpoint).resolve(world);checkAncestors(root);Files.createDirectories(root);checkAncestors(root);
    }
    private static void checkAncestors(Path path)throws IOException{
        for(Path p=path;p!=null;p=p.getParent()){
            // One no-follow stat supplies both existence and type. Still recheck
            // every ancestor at each original boundary, including before commit.
            BasicFileAttributes attr;
            try {
                attr = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException missing) {
                continue;
            }
            if(attr.isSymbolicLink()||attr.isOther()||!attr.isDirectory())throw new IOException("Cache path is redirected or not a directory");
        }
    }
    private Path path(String hash)throws IOException{if(!BuildingCacheBlob.validHash(hash))throw new IOException("Invalid cache key");checkAncestors(root);return root.resolve(hash+".rfc");}
    public synchronized byte[] read(String hash)throws IOException{
        var entry=readEntry(hash);return entry==null?null:entry.content();
    }
    public synchronized Entry readEntry(String hash)throws IOException{
        try(var metric=PipelineMetrics.begin(CACHE_READ)){
            if(!BuildingCacheBlob.validHash(hash))throw new IOException("Invalid cache key");
            byte[] stored=readFile(root.resolve(hash+".rfc"));
            if(stored==null)return null;
            var bytes=java.nio.ByteBuffer.wrap(stored);byte[] result=stored,index=null,compiled=null;
            if(bytes.remaining()>=16&&bytes.getInt(0)==COMPILED_V1){
                bytes.getInt();int length=bytes.getInt(),built=bytes.getInt(),meta=bytes.getInt();
                if(length<=0||length>BuildingCacheBlob.MAX_COMPRESSED||bytes.remaining()<length)throw new IOException("Invalid source file length");
                result=new byte[length];bytes.get(result);
                if(built>0&&built<=BuildingCacheBlob.MAX_COMPRESSED&&(meta==0||meta==BuildingSliceHeights.ENCODED_BYTES)
                        &&bytes.remaining()==32+built+meta){
                    var digest=new byte[32];bytes.get(digest);var output=new byte[built];bytes.get(output);
                    if(Arrays.equals(digest,compiledChecksum(hash,output)))compiled=output;
                    if(meta>0){index=new byte[meta];bytes.get(index);}
                }
            }else if(BuildingPreparedPak.isPak(result)){
                var frames=BuildingPreparedPak.decodeSmall(result);result=frames.remove(hash);
                if(result==null)throw new IOException("Missing local PAK content");
                for(byte[] metadata:frames.values()){
                    if(metadata.length==BuildingSliceHeights.ENCODED_BYTES&&java.nio.ByteBuffer.wrap(metadata).getInt()==0x52464831)index=metadata;
                }
            }else if(bytes.remaining()>=INDEXED_HEADER&&bytes.getInt(0)==INDEXED_MAGIC){
                bytes.getInt();int length=bytes.getInt(),indexLength=bytes.getInt();
                if(length<=0||length>BuildingCacheBlob.MAX_COMPRESSED||bytes.remaining()<length)throw new IOException("Invalid indexed cache content");
                result=new byte[length];bytes.get(result);
                // Invalid optional metadata is rebuilt locally; verified content remains usable.
                if(indexLength==BuildingSliceHeights.ENCODED_BYTES&&bytes.remaining()==indexLength){index=new byte[indexLength];bytes.get(index);}
            }
            if(result.length>BuildingCacheBlob.MAX_COMPRESSED)throw new IOException("Invalid cache content size");
            BuildingCacheBlob.verify(hash,result);metric.units(1).bytes(stored.length);return new Entry(result,index,compiled);
        }
    }
    private byte[] readFile(Path file)throws IOException{
        if(nativeReads){
            try{
                byte[] data=WindowsCacheFileRead.tryRead(file,MAX_STORED_BYTES);
                if(data!=null)return data;
            }catch(LinkageError|SecurityException unavailable){nativeReads=false;}
        }
        checkAncestors(root);
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return null;
        try(var channel=Files.newByteChannel(file,Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS))){
            long size=channel.size();
            if(size<=0||size>MAX_STORED_BYTES)throw new IOException("Invalid cache file size");
            var buffer=java.nio.ByteBuffer.allocate((int)size);
            while(buffer.hasRemaining())if(channel.read(buffer)<0)throw new EOFException();
            return buffer.array();
        }
    }
    public synchronized void put(String hash,byte[] data)throws IOException{
        put(hash,data,null);
    }
    /** Optional index shares the same atomic write and approved-cleanup identity.
     * Legacy raw .rfc files remain readable; network blobs and their hashes are unchanged.
     */
    public synchronized void put(String hash,byte[] data,BuildingSliceHeights index)throws IOException{
        try(var metric=PipelineMetrics.begin(CACHE_WRITE)){
        BuildingCacheBlob.verify(hash,data);var verified=BuildingCacheBlob.decode(data);Path file=path(hash);
        byte[] stored=data;
        if(BuildingSectionInputs.matches(data)){
            byte[] compiled=verified.encodeMaterialized(),metadata=index==null?new byte[0]:index.encode(hash);
            stored=java.nio.ByteBuffer.allocate(48+data.length+compiled.length+metadata.length)
                    .putInt(COMPILED_V1).putInt(data.length).putInt(compiled.length).putInt(metadata.length)
                    .put(data).put(compiledChecksum(hash,compiled)).put(compiled).put(metadata).array();
        }else if(index!=null){var metadata=index.encode(hash);stored=java.nio.ByteBuffer.allocate(INDEXED_HEADER+data.length+metadata.length)
                .putInt(INDEXED_MAGIC).putInt(data.length).putInt(metadata.length).put(data).put(metadata).array();}
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)){var attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);if(!attrs.isRegularFile()||attrs.isOther())throw new IOException("Unsafe cache file");}
        Path tmp=Files.createTempFile(root,"pending-",".tmp");try{
            Files.write(tmp,stored,StandardOpenOption.TRUNCATE_EXISTING);checkAncestors(root);
            try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
        metric.units(1).bytes(stored.length);
        }
    }
    private static byte[] compiledChecksum(String sourceHash,byte[] compiled){
        try{
            var sha=java.security.MessageDigest.getInstance("SHA-256");
            sha.update(java.nio.ByteBuffer.allocate(4).putInt(COMPILED_V1).array());
            sha.update(HexFormat.of().parseHex(sourceHash));return sha.digest(compiled);
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    public synchronized boolean removeApproved(String hash,Set<String> pinned)throws IOException{
        if(pinned.contains(hash))return false;Path file=path(hash);if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return false;
        var attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);if(!attrs.isRegularFile()||attrs.isOther())throw new IOException("Refusing redirected cache file");
        boolean removed=Files.deleteIfExists(file);Path owners=root.resolve(hash+".owners");
        if(Files.isRegularFile(owners,LinkOption.NOFOLLOW_LINKS))Files.deleteIfExists(owners);return removed;
    }
    public synchronized String owners(String hash)throws IOException{
        path(hash);Path file=root.resolve(hash+".owners");if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return "";
        try(var channel=Files.newByteChannel(file,Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS))){if(channel.size()>8192)return "*";var bytes=java.nio.ByteBuffer.allocate((int)channel.size());while(bytes.hasRemaining())if(channel.read(bytes)<0)throw new EOFException();return new String(bytes.array(),java.nio.charset.StandardCharsets.UTF_8);}
    }
    public synchronized void tag(String hash,String owner)throws IOException{
        if(owner.isBlank()||owner.length()>4096||!owner.matches("[0-9a-f,@-]+"))return;String before=owners(hash);if(before.equals("*"))return;
        var set=new LinkedHashSet<>(Arrays.asList(before.split(";")));set.remove("");if(!set.add(owner))return;String next=String.join(";",set);if(next.length()>8192)next="*";
        Path tmp=Files.createTempFile(root,"owners-",".tmp");try{Files.writeString(tmp,next);checkAncestors(root);Files.move(tmp,root.resolve(hash+".owners"),StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}
    }
    /** Streaming inventory: callers bound each page; unrelated files are never returned or removed. */
    public DirectoryStream<Path> inventory()throws IOException{checkAncestors(root);return Files.newDirectoryStream(root,p->p.getFileName().toString().matches("[0-9a-f]{64}\\.rfc")&&Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS));}
    /** Names are hints only. Never open individual blobs while advertising the cache.
     * readEntry performs the normal path and content validation on an actual use. */
    public BuildingCacheInventoryHint inventoryHint()throws IOException{
        checkAncestors(root);
        var hint=new BuildingCacheInventoryHint();int found=0;
        long deadline=System.nanoTime()+250_000_000L;
        try(var files=Files.newDirectoryStream(root,"*.rfc")){
            for(var file:files){
                if(Thread.currentThread().isInterrupted()||System.nanoTime()>=deadline)break;
                String name=file.getFileName().toString();
                if(name.length()!=68)continue;
                String hash=name.substring(0,64);
                if(!BuildingCacheBlob.validHash(hash))continue;
                hint.add(hash);
                if(++found>=BuildingCacheInventoryHint.MAX_FILES)break;
            }
        }
        return found==0?null:hint;
    }
}

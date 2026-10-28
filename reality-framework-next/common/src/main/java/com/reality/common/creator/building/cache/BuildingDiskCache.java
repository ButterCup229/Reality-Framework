package com.reality.common.creator.building.cache;

import com.reality.common.diagnostics.PipelineMetrics;
import static com.reality.common.diagnostics.PipelineMetrics.Stage.*;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

/** Own hash-named blobs only. Unlimited disk size; explicit server-approved cleanup, no recursive deletion. */
public final class BuildingDiskCache {
    private final Path root;
    public BuildingDiskCache(Path trustedRoot,String endpoint,String world)throws IOException{
        if(!BuildingCacheBlob.validHash(endpoint)||!BuildingCacheBlob.validHash(world))throw new IOException("Invalid cache namespace");
        Path base=trustedRoot.toAbsolutePath().normalize();checkAncestors(base);Files.createDirectories(base);checkAncestors(base);
        root=base.resolve(endpoint).resolve(world);checkAncestors(root);Files.createDirectories(root);checkAncestors(root);
    }
    private static void checkAncestors(Path path)throws IOException{
        for(Path p=path;p!=null;p=p.getParent())if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)){
            var attr=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(attr.isSymbolicLink()||attr.isOther()||!attr.isDirectory())throw new IOException("Cache path is redirected or not a directory");
        }
    }
    private Path path(String hash)throws IOException{if(!BuildingCacheBlob.validHash(hash))throw new IOException("Invalid cache key");checkAncestors(root);return root.resolve(hash+".rfc");}
    public synchronized byte[] read(String hash)throws IOException{
        try(var metric=PipelineMetrics.begin(CACHE_READ)){
        Path file=path(hash);if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return null;
        try(var channel=Files.newByteChannel(file,Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS))){
            long size=channel.size();if(size<=0||size>BuildingCacheBlob.MAX_COMPRESSED)throw new IOException("Invalid cache file size");
            var bytes=java.nio.ByteBuffer.allocate((int)size);while(bytes.hasRemaining())if(channel.read(bytes)<0)throw new EOFException();byte[] result=bytes.array();BuildingCacheBlob.verify(hash,result);metric.units(1).bytes(result.length);return result;
        }
        }
    }
    public synchronized void put(String hash,byte[] data)throws IOException{
        try(var metric=PipelineMetrics.begin(CACHE_WRITE)){
        BuildingCacheBlob.verify(hash,data);BuildingCacheBlob.decode(data);Path file=path(hash);
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)){var attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);if(!attrs.isRegularFile()||attrs.isOther())throw new IOException("Unsafe cache file");}
        Path tmp=Files.createTempFile(root,"pending-",".tmp");try{
            Files.write(tmp,data,StandardOpenOption.TRUNCATE_EXISTING);checkAncestors(root);
            try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
        metric.units(1).bytes(data.length);
        }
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
}

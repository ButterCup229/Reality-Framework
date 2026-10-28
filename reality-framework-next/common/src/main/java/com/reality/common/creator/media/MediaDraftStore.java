package com.reality.common.creator.media;

import java.nio.file.*;
import java.io.*;
import java.util.*;
import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.creator.media.CanvasMediaAction;

/** Uploaded media remains a draft until publication. Names are content hashes, never user paths. */
public final class MediaDraftStore {
    public static final int CHUNK=512*1024;
    private final Path root;
    private final Map<UUID,Upload> uploads=new HashMap<>();
    private record Upload(String hash,int parts,int next,long touched,ByteArrayOutputStream bytes){}
    public MediaDraftStore(Path data)throws IOException{root=data.resolve("media-drafts").toAbsolutePath().normalize();Files.createDirectories(root);}
    public Optional<MediaPackage> upload(UUID player,String hash,int part,int parts,byte[] bytes)throws IOException{
        if(!hash.matches("[a-f0-9]{64}")||parts<1||parts>20||part<0||part>=parts||bytes.length<1||bytes.length>CHUNK||part<parts-1&&bytes.length!=CHUNK)throw new IOException("媒体分片无效");
        long now=System.nanoTime();uploads.values().removeIf(u->now-u.touched()>120_000_000_000L);
        Upload u=uploads.get(player);if(part==0){if(uploads.size()>=2&&!uploads.containsKey(player))throw new IOException("媒体导入忙，请稍后重试");u=new Upload(hash,parts,0,now,new ByteArrayOutputStream());}
        if(u==null||!u.hash().equals(hash)||u.parts()!=parts||u.next()!=part)throw new IOException("媒体上传顺序错误，请重新导入");
        u.bytes().write(bytes);if(u.bytes().size()>MediaPackage.MAX_BYTES)throw new IOException("媒体包超过 10 MiB");
        if(part+1<parts){uploads.put(player,new Upload(hash,parts,part+1,now,u.bytes()));return Optional.empty();}
        uploads.remove(player);byte[] full=u.bytes().toByteArray();if(!ServerResourceManager.computeSha256(full).equals(hash))throw new IOException("媒体上传校验失败");
        var media=MediaPackage.read(full);var target=root.resolve(hash+".rfm");
        if(!Files.exists(target)){long size;try(var files=Files.list(root)){size=files.filter(Files::isRegularFile).mapToLong(p->{try{return Files.size(p);}catch(IOException e){return 100L*1024*1024;}}).sum();}
            if(size+full.length>100L*1024*1024)throw new IOException("世界媒体草稿超过 100 MiB，请整理 media-drafts");
            var temp=Files.createTempFile(root,".media-",".part");try{Files.write(temp,full);Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temp);}}
        return Optional.of(media);
    }
    public byte[] read(String hash,Path assets)throws IOException{
        if(!hash.matches("[a-f0-9]{64}"))throw new IOException("媒体身份无效");Path file=root.resolve(hash+".rfm");if(!Files.isRegularFile(file))file=assets.resolve("media").resolve(hash+".rfm");
        if(!Files.isRegularFile(file)||Files.isSymbolicLink(file)||Files.size(file)>MediaPackage.MAX_BYTES)throw new IOException("媒体素材缺失，请重新导入");return Files.readAllBytes(file);
    }
    public void publish(Collection<CanvasMediaAction> actions,Path assets)throws IOException{
        var mediaRoot=assets.resolve("media").toAbsolutePath().normalize();Files.createDirectories(mediaRoot);
        var plans=new LinkedHashMap<Path,byte[]>();
        for(var a:actions){if(!a.hasResource())continue;Path dest=mediaRoot.resolve(a.hash()+".rfm"),source=Files.isRegularFile(dest)?dest:root.resolve(a.hash()+".rfm");
            if(!Files.isRegularFile(source)||Files.isSymbolicLink(source)||Files.size(source)>MediaPackage.MAX_BYTES)throw new IOException("媒体素材缺失，请重新导入："+a.hash());
            var bytes=Files.readAllBytes(source);if(!ServerResourceManager.computeSha256(bytes).equals(a.hash())||!MediaPackage.read(bytes).kind().equals(a.kind()))throw new IOException("媒体素材校验失败");plans.put(dest,bytes);}
        for(var e:plans.entrySet())if(!Files.exists(e.getKey())){var temp=Files.createTempFile(mediaRoot,".media-",".part");try{Files.write(temp,e.getValue());Files.move(temp,e.getKey(),StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temp);}}
    }
}

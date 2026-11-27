package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.storage.*;
import com.reality.common.path.SafePathAncestors;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** RF columns in vanilla RegionFile allocation/compression. The payload is RF's
 * versioned prepared-data directory, not a vanilla Chunk NBT or an Axiom file. */
final class BuildingMcaDeltas implements BuildingDeltaFiles {
    private static final RegionStorageInfo INFO=new RegionStorageInfo("reality-building",ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse("minecraft:overworld")),"prepared-delta");
    private static final int MAGIC=0x52464431, MAX_COLUMN=64*1024*1024;
    private final Path directory;
    private final boolean writing;
    private final Map<String,RegionFile> regions=new LinkedHashMap<>();
    private final Set<Path> spills=new LinkedHashSet<>();
    BuildingMcaDeltas(Path directory,boolean writing)throws IOException{
        this.directory=directory;this.writing=writing;SafePathAncestors.validateRealAncestors(directory);
        if(writing){if(Files.exists(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("MCA generation already exists");Files.createDirectories(directory);}
        else if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing MCA generation");
    }
    private RegionFile region(Column column)throws IOException{
        if(column.x()<(-30_000_000>>4)||column.x()>(30_000_000>>4)||column.z()<(-30_000_000>>4)||column.z()>(30_000_000>>4))throw new IOException("MCA column out of world bounds");
        String name="r."+(column.x()>>5)+"."+(column.z()>>5)+".mca";
        var present=regions.get(name);if(present!=null)return present;
        Path file=directory.resolve(name);SafePathAncestors.validateRealAncestors(file);
        if(Files.isSymbolicLink(file))throw new IOException("MCA must not be a link");
        // 1.21.1's false flag disables DSYNC, NOT writes: it opens CREATE/RW,
        // and close() pads to a sector boundary (using an int file size). Reject
        // damaged lengths before opening so even failed reads leave bytes intact.
        // Its constructor only repairs offsets in memory; reads/close do not
        // write that header. This is not an OS read-only handle and assumes no
        // concurrent external replacement/truncation of committed generations.
        if(!writing){
            BuildingFileReader.safe(file);long size=Files.size(file);
            if(size<8192||size%4096!=0||size>Integer.MAX_VALUE)throw new IOException("Invalid MCA file length");
        }
        var opened=new RegionFile(INFO,file,directory,RegionFileVersion.VERSION_LZ4,false);regions.put(name,opened);return opened;
    }
    @Override public Map<String,byte[]> read(Column column)throws IOException{
        if(writing)throw new IOException("Cannot read an uncommitted generation");
        // RegionFile's external .mcc spill file is also confined to this generation.
        Path external=directory.resolve("c."+column.x()+"."+column.z()+".mcc");SafePathAncestors.validateRealAncestors(external);
        if(Files.isSymbolicLink(external))throw new IOException("MCA spill must not be a link");
        try(var in=region(column).getChunkDataInputStream(new ChunkPos(column.x(),column.z()))){
            if(in==null||in.readInt()!=MAGIC)throw new IOException("Missing RF MCA column");
            int count=in.readInt();if(count<1||count>8192)throw new IOException("Invalid RF MCA directory");
            var result=new LinkedHashMap<String,byte[]>();int bytes=0;
            for(int i=0;i<count;i++){
                String hash=in.readUTF();int length=in.readInt();
                if(!hash.matches("[0-9a-f]{64}")||length<1||length>3*1024*1024||(bytes+=length)>MAX_COLUMN)throw new IOException("RF MCA content exceeds budget");
                byte[] data=in.readNBytes(length);if(data.length!=length||result.put(hash,data)!=null)throw new IOException("Truncated or repeated RF MCA content");
            }
            if(in.read()!=-1)throw new IOException("Trailing RF MCA bytes");return result;
        }
    }
    @Override public void write(Column column,Map<String,byte[]> contents)throws IOException{
        if(!writing)throw new IOException("Committed MCA generation is immutable");
        if(contents.isEmpty()||contents.size()>8192||contents.values().stream().mapToLong(b->b.length).sum()>MAX_COLUMN)throw new IOException("RF MCA column exceeds budget");
        try(var out=region(column).getChunkDataOutputStream(new ChunkPos(column.x(),column.z()))){
            out.writeInt(MAGIC);out.writeInt(contents.size());
            for(var row:new TreeMap<>(contents).entrySet()){if(!BuildingPreparedPak.hash(row.getValue()).equals(row.getKey()))throw new IOException("RF MCA hash mismatch");out.writeUTF(row.getKey());out.writeInt(row.getValue().length);out.write(row.getValue());}
        }
        Path external=directory.resolve("c."+column.x()+"."+column.z()+".mcc");
        if(Files.exists(external,LinkOption.NOFOLLOW_LINKS)){BuildingFileReader.safe(external);spills.add(external);}
        else spills.remove(external);
    }
    private void forceSpills()throws IOException{
        SafePathAncestors.validateRealAncestors(directory);
        // RegionFile writes oversized columns to an external temp and renames it
        // without force(). Its flush()/close() only force the .mca channel.
        // Include remembered files so a removed spill also prevents commit.
        var pending=new LinkedHashSet<>(spills);
        try(var paths=Files.newDirectoryStream(directory,"*.mcc")){for(Path path:paths)pending.add(path);}
        catch(DirectoryIteratorException failure){throw failure.getCause();}
        for(Path path:pending){
            BuildingFileReader.safe(path);
            try(var channel=FileChannel.open(path,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){channel.force(true);}
        }
    }
    @Override public void close()throws IOException{
        IOException failure=null;
        if(writing)try{forceSpills();}catch(IOException e){failure=e;}
        for(var region:regions.values()){
            if(writing)try{region.flush();}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
            try{region.close();}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
        }
        regions.clear();if(failure!=null)throw failure;
    }
}

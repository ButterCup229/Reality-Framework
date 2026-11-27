package com.reality.common.creator.building.storage;

import com.reality.common.resource.ContentHash;
import com.reality.common.path.SafePathAncestors;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** RF PAK v1: sorted content-addressed directory and independently decodable prepared
 * frames. No UE format, embedded executable, or global Minecraft registry IDs. */
public final class BuildingPreparedPak implements AutoCloseable {
    private static final int MAGIC=0x52465031, HEADER=12, ROW=44, MAX_ENTRIES=2_000_000;
    private final BuildingFileReader reader;
    private final Map<String,BuildingFileReader.Range> index=new LinkedHashMap<>();
    public BuildingPreparedPak(Path path)throws IOException{
        reader=BuildingFileReader.open(path);
        try{
            var header=ByteBuffer.wrap(reader.read(List.of(new BuildingFileReader.Range(0,HEADER))).getFirst());
            if(header.getInt()!=MAGIC||header.getInt()!=1)throw new IOException("Unsupported RF PAK");
            int count=header.getInt();if(count<0||count>MAX_ENTRIES)throw new IOException("Invalid RF PAK directory");
            long end=HEADER+(long)ROW*count,length=Files.size(path);String previous="";
            for(int start=0;start<count;){
                int rows=Math.min(4096,count-start);var data=ByteBuffer.wrap(reader.read(List.of(new BuildingFileReader.Range(HEADER+(long)start*ROW,rows*ROW))).getFirst());
                for(int i=0;i<rows;i++){
                    byte[] digest=new byte[32];data.get(digest);String hash=HexFormat.of().formatHex(digest);long offset=data.getLong();int size=data.getInt();
                    if(hash.compareTo(previous)<=0||offset!=end||size<1||size>3*1024*1024||offset>length-size)throw new IOException("Invalid RF PAK frame");
                    index.put(hash,new BuildingFileReader.Range(offset,size));previous=hash;end=offset+size;
                }
                start+=rows;
            }
            if(end!=length)throw new IOException("RF PAK length mismatch");
        }catch(IOException|RuntimeException|Error failure){reader.close();throw failure;}
    }
    public Set<String> hashes(){return Collections.unmodifiableSet(index.keySet());}
    public int size(String hash)throws IOException{var range=index.get(hash);if(range==null)throw new IOException("Missing RF PAK content");return range.length();}
    /** Small local derived packs share the production PAK layout. Bounded in-memory
     * IO avoids extra file opens for the client's existing content-addressed cache. */
    public static byte[] encodeSmall(Map<String,byte[]> contents)throws IOException{
        if(contents.isEmpty()||contents.size()>3)throw new IOException("Invalid local PAK entry count");
        var sorted=new TreeMap<>(contents);int length=HEADER+ROW*sorted.size();
        for(var row:sorted.entrySet()){
            if(row.getValue().length<1||row.getValue().length>262144||!hash(row.getValue()).equals(row.getKey()))throw new IOException("Invalid local PAK content");
            length=Math.addExact(length,row.getValue().length);
        }
        var data=ByteBuffer.allocate(length).putInt(MAGIC).putInt(1).putInt(sorted.size());
        long offset=HEADER+(long)ROW*sorted.size();
        for(var row:sorted.entrySet()){data.put(HexFormat.of().parseHex(row.getKey())).putLong(offset).putInt(row.getValue().length);offset+=row.getValue().length;}
        sorted.values().forEach(data::put);return data.array();
    }
    public static boolean isPak(byte[] data){return data.length>=HEADER&&ByteBuffer.wrap(data).getInt()==MAGIC;}
    public static Map<String,byte[]> decodeSmall(byte[] bytes)throws IOException{
        if(bytes.length<HEADER||bytes.length>3*262144+HEADER+3*ROW)throw new IOException("Invalid local PAK size");
        var data=ByteBuffer.wrap(bytes);
        if(data.getInt()!=MAGIC||data.getInt()!=1)throw new IOException("Unsupported local PAK");
        int count=data.getInt();if(count<1||count>3||data.remaining()<count*ROW)throw new IOException("Invalid local PAK count");
        long end=HEADER+(long)ROW*count;String previous="";var result=new LinkedHashMap<String,byte[]>();
        for(int i=0;i<count;i++){
            byte[] digest=new byte[32];data.get(digest);String key=HexFormat.of().formatHex(digest);long offset=data.getLong();int size=data.getInt();
            if(key.compareTo(previous)<=0||offset!=end||size<1||size>262144||offset>bytes.length-size)throw new IOException("Invalid local PAK directory");
            byte[] frame=Arrays.copyOfRange(bytes,(int)offset,(int)offset+size);
            if(!hash(frame).equals(key))throw new IOException("Local PAK checksum mismatch");
            result.put(key,frame);previous=key;end=offset+size;
        }
        if(end!=bytes.length)throw new IOException("Trailing local PAK data");return result;
    }
    public String backend(){return reader.backend();}
    public Map<String,byte[]> read(Collection<String> hashes)throws IOException{
        var wanted=new ArrayList<>(new TreeSet<>(hashes));var result=new HashMap<String,byte[]>();
        for(int offset=0;offset<wanted.size();){
            var ranges=new ArrayList<BuildingFileReader.Range>();int size=0;
            while(offset+ranges.size()<wanted.size()&&ranges.size()<64){
                var range=index.get(wanted.get(offset+ranges.size()));if(range==null)throw new IOException("Missing RF PAK content");
                if(size+range.length()>BuildingFileReader.MAX_BATCH_BYTES)break;ranges.add(range);size+=range.length();
            }
            var bytes=reader.read(ranges);
            for(int i=0;i<bytes.size();i++){String key=wanted.get(offset+i);if(!hash(bytes.get(i)).equals(key))throw new IOException("RF PAK content hash mismatch");result.put(key,bytes.get(i));}
            offset+=ranges.size();
        }
        return result;
    }
    public static void write(Path target,Map<String,byte[]> contents)throws IOException{
        SafePathAncestors.validateRealAncestors(target);if(Files.exists(target,LinkOption.NOFOLLOW_LINKS))throw new IOException("RF PAK generation exists");
        if(contents.size()>MAX_ENTRIES)throw new IOException("RF PAK directory too large");
        var sorted=new TreeMap<>(contents);Files.createDirectories(target.getParent());
        try(var channel=FileChannel.open(target,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            // One stream for the contiguous directory and payload. Thousands of tiny frames
            // must not each incur a separate native file write.
            var out=new DataOutputStream(new BufferedOutputStream(java.nio.channels.Channels.newOutputStream(channel),256*1024));
            out.writeInt(MAGIC);out.writeInt(1);out.writeInt(sorted.size());
            long offset=HEADER+(long)ROW*sorted.size();
            for(var entry:sorted.entrySet()){
                byte[] value=entry.getValue();
                if(value.length<1||value.length>3*1024*1024||!hash(value).equals(entry.getKey()))throw new IOException("Invalid RF PAK content");
                out.write(HexFormat.of().parseHex(entry.getKey()));out.writeLong(offset);out.writeInt(value.length);
                offset+=value.length;
            }
            for(byte[] bytes:sorted.values())out.write(bytes);
            out.flush();channel.force(true);
        }
    }
    public static String hash(byte[] bytes) {
        return ContentHash.sha256(bytes);
    }
    @Override public void close()throws IOException{reader.close();}
}

package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.reality.common.creator.building.storage.BuildingPreparedPak;
import it.unimi.dsi.fastutil.longs.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Content-addressed pages for the isolated static BLOCK-light experiment. Each
 * complete section has one geometry digest, shared by all neighboring proofs. */
public final class BuildingBlockLightIndex {
    private static final int LEGACY=0x52424c31, MAGIC=0x52424c32, PAGE=2048, LIMIT=2_000_000;
    public record Entry(long section,String neighborhood,String frame,BlockLightMask mask){}
    public record Catalog(List<Entry> entries,Long2ObjectMap<String> dependencies,BlockLightShell shell){}
    private BuildingBlockLightIndex(){}
    private static String store(Map<String,byte[]> contents,byte[] data){
        String key=BuildingPreparedPak.hash(data);contents.putIfAbsent(key,data);return key;
    }
    private static String digest(DataInputStream in)throws IOException{
        byte[] data=new byte[32];in.readFully(data);return HexFormat.of().formatHex(data);
    }
    private static void digest(DataOutputStream out,String value)throws IOException{out.write(HexFormat.of().parseHex(value));}
    public static String write(Map<String,byte[]> contents,List<Entry> entries,Map<Long,String> geometry,BlockLightShell shell)throws IOException{
        var sorted=new ArrayList<>(geometry.entrySet());sorted.sort(Map.Entry.comparingByKey());
        var header=new ByteArrayOutputStream();
        try(var root=new DataOutputStream(header)){
            root.writeInt(MAGIC);shell.write(root);
            for(int table=0;table<2;table++){
                int count=table==0?entries.size():sorted.size();if(count>LIMIT)throw new IOException("Too many light sections");
                root.writeInt(count);
                for(int first=0;first<count;first+=PAGE){
                    var bytes=new ByteArrayOutputStream();
                    try(var page=new DataOutputStream(new DeflaterOutputStream(bytes))){
                        for(int i=first;i<Math.min(first+PAGE,count);i++){
                            if(table==0){var e=entries.get(i);page.writeLong(e.section);digest(page,e.neighborhood);digest(page,e.frame);e.mask.write(page);}
                            else{var e=sorted.get(i);page.writeLong(e.getKey());digest(page,e.getValue());}
                        }
                    }
                    digest(root,store(contents,bytes.toByteArray()));
                }
            }
        }
        return store(contents,header.toByteArray());
    }
    public static Catalog read(BuildingPreparedPak pak,String hash)throws IOException{
        byte[] header=pak.read(List.of(hash)).get(hash);
        if(header.length>0&&header[0]=='['){
            var legacy=new Gson().fromJson(new String(header,StandardCharsets.UTF_8),Entry[].class);
            return new Catalog(Arrays.stream(legacy).map(e->new Entry(e.section,e.neighborhood,e.frame,BlockLightMask.ALL)).toList(),Long2ObjectMaps.emptyMap(),null);
        }
        var rows=new ArrayList<Entry>();var deps=new Long2ObjectOpenHashMap<String>();
        var positions=new LongOpenHashSet();BlockLightShell shell;
        try(var in=new DataInputStream(new ByteArrayInputStream(header))){
            int format=in.readInt();if(format!=MAGIC&&format!=LEGACY)throw new IOException("Unknown light directory");
            shell=format==MAGIC?BlockLightShell.read(in):null;
            for(int table=0;table<2;table++){
                int count=in.readInt();if(count<0||count>LIMIT)throw new IOException("Invalid light section count");
                var keys=new ArrayList<String>();for(int i=0;i<count;i+=PAGE)keys.add(digest(in));
                var pages=pak.read(keys);
                for(int i=0;i<keys.size();i++){
                    try(var page=new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(pages.get(keys.get(i)))))){
                        for(int j=0;j<Math.min(PAGE,count-i*PAGE);j++){
                            long key=page.readLong();
                            if(table==0){
                                if(!positions.add(key))throw new IOException("Duplicate baked section");
                                String proof=digest(page),frame=digest(page);
                                var mask=shell==null?BlockLightMask.ALL:BlockLightMask.read(page);
                                if(shell!=null&&mask.minus(shell.core(net.minecraft.core.SectionPos.of(key)))!=BlockLightMask.NONE)
                                    throw new IOException("Static light outside the owned interior");
                                rows.add(new Entry(key,proof,frame,mask));
                            }else if(deps.put(key,digest(page))!=null)throw new IOException("Duplicate geometry section");
                        }
                        if(page.read()!=-1)throw new IOException("Trailing light page data");
                    }
                }
            }
            if(in.read()!=-1)throw new IOException("Trailing light directory data");
        }
        return new Catalog(List.copyOf(rows),Long2ObjectMaps.unmodifiable(deps),shell);
    }
}

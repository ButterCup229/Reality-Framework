package com.reality.common.creator.building.storage;

import com.google.gson.GsonBuilder;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in paired measurement on an existing immutable RF PAK. No world load,
 * rewriting of source data, new dependency or build-rule change. */
class BuildingFileReadProbeTest {
    @Test void compareAdjacentReadsOnPreparedPak() throws Exception {
        String source=System.getenv("REALITY_BUILDING_PAK_READ_PROBE");
        assumeTrue(source!=null&&!source.isBlank(),"explicit prepared PAK fixture required");
        Path path=Path.of(source), report=Path.of(Objects.requireNonNull(System.getenv("REALITY_BUILDING_PAK_READ_REPORT")));
        assertFalse(Files.exists(report),"do not replace prior measurement");
        BuildingFileReader.safe(path);
        byte[] file=Files.readAllBytes(path);
        var header=ByteBuffer.wrap(file);assertEquals(0x52465031,header.getInt());assertEquals(1,header.getInt());
        int count=header.getInt();assertTrue(count>64&&count<=2_000_000);
        var ranges=new ArrayList<BuildingFileReader.Range>();
        var hashes=new ArrayList<String>();
        for(int i=0;i<count;i++){
            byte[] hash=new byte[32];header.get(hash);hashes.add(HexFormat.of().formatHex(hash));
            ranges.add(new BuildingFileReader.Range(header.getLong(),header.getInt()));
        }
        var batches=new ArrayList<List<BuildingFileReader.Range>>();
        for(int first=0;first<ranges.size();){
            int end=first,bytes=0;
            while(end<ranges.size()&&end-first<64&&bytes+ranges.get(end).length()<=BuildingFileReader.MAX_BATCH_BYTES)
                bytes+=ranges.get(end++).length();
            assertTrue(end>first);batches.add(List.copyOf(ranges.subList(first,end)));first=end;
        }
        var samples=new ArrayList<Map<String,Object>>();long checksum=0;
        for(int round=-8;round<16;round++)for(int order=0;order<2;order++){
            int group=((round+order)&1)==0?1:64;
            try(var reader=new FileChannelBuildingReader(path,group)){
                long start=System.nanoTime();var contents=new ArrayList<byte[]>(count);
                for(var batch:batches)contents.addAll(reader.read(batch));
                long elapsed=System.nanoTime()-start;
                for(int i=0;i<count;i++){
                    assertEquals(hashes.get(i),BuildingPreparedPak.hash(contents.get(i)),"every returned frame is independently verified");
                    checksum+=contents.get(i)[0]+contents.get(i).length;
                }
                if(round>=0)samples.add(Map.of("round",round,"group",group,"nanos",elapsed,"readCalls",reader.readCalls()));
            }
        }
        assertArrayEquals(file,Files.readAllBytes(path),"probe cannot modify source");
        var result=new LinkedHashMap<String,Object>();
        result.put("source",path.toString());result.put("sourceSha256",BuildingPreparedPak.hash(file));
        result.put("entries",count);result.put("fileBytes",file.length);result.put("requestedBytes",ranges.stream().mapToLong(BuildingFileReader.Range::length).sum());
        result.put("warmupPairs",8);result.put("measuredPairs",16);result.put("cacheCondition","warm OS file cache; new owned reader per path; alternating order");
        result.put("scope","requested content reads and output arrays only; hashes verified after timing; not startup or switching");
        result.put("checksum",checksum);result.put("samples",samples);
        Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(result));
    }
}

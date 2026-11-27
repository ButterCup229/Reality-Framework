package com.reality.common.creator.building;

import java.util.*;

/** Single-owner, section-ordered world capture. Only the current section has
 * mutable voxel arrays; completed sections retain palettes. Nothing is applied
 * to the recording until finish, so cancellation can discard the whole buffer. */
public final class BuildingCaptureBuffer {
    private final BuildingScene.Box box;
    private final Map<String,BuildingCellMap.Slice> actuals=new HashMap<>(),overrides=new HashMap<>();
    private long completedSections, packedSections, copiedPackedSections;
    private final BuildingScene.Cell[] actual=new BuildingScene.Cell[4096],selected=new BuildingScene.Cell[4096];
    private int sx,sy,sz,x,y,z,minX,minY,minZ,maxX,maxY,maxZ;
    private boolean complete,finished;
    private long retainedBytes=65536;
    public BuildingCaptureBuffer(BuildingScene.Box box){
        this.box=Objects.requireNonNull(box);sx=box.min().x()>>4;sy=box.min().y()>>4;sz=box.min().z()>>4;startSection();
    }
    private void startSection(){
        minX=Math.max(sx<<4,box.min().x());maxX=Math.min((sx<<4)+15,box.max().x());
        minY=Math.max(sy<<4,box.min().y());maxY=Math.min((sy<<4)+15,box.max().y());
        minZ=Math.max(sz<<4,box.min().z());maxZ=Math.min((sz<<4)+15,box.max().z());
        x=minX;y=minY;z=minZ;
    }
    public boolean complete(){return complete;}
    public long completedSections(){return completedSections;}
    /** Includes clipped palettes; copiedPackedSections is the subset retaining complete native words. */
    public long packedSections(){return packedSections;}
    public long copiedPackedSections(){return copiedPackedSections;}
    /** Includes section tables and mutable arrays, excludes borrowed Cell objects. */
    public long retainedBytes(){return retainedBytes;}
    public BuildingScene.Pos position(){if(complete||finished)throw new IllegalStateException("Capture is complete");return new BuildingScene.Pos(x,y,z);}
    /** Null/null skips an excluded coordinate; explicit air must be a real Cell. */
    public void accept(BuildingScene.Cell original,BuildingScene.Cell value){
        if(complete||finished)throw new IllegalStateException("Capture is complete");
        if((original==null)!=(value==null))throw new IllegalArgumentException("Missing capture pair");
        int index=(x&15)<<8|(y&15)<<4|z&15;actual[index]=original;selected[index]=value;
        if(y<maxY){y++;return;}y=minY;
        if(z<maxZ){z++;return;}z=minZ;
        if(x<maxX){x++;return;}
        var min=new BuildingScene.Pos(sx<<4,sy<<4,sz<<4);
        var a=BuildingCellMap.Slice.compact(min,actual);
        if(!a.isEmpty()){
            var b=Arrays.equals(actual,selected)?a:BuildingCellMap.Slice.compact(min,selected);
            storeSection(a,b);
        }
        Arrays.fill(actual,null);Arrays.fill(selected,null);
        nextSection();
    }

    /** A bulk read may start only at the beginning of the clipped section. */
    public boolean atSectionStart(){return !complete && x==minX && y==minY && z==minZ;}
    public int existingInSection(Map<String,BuildingScene.Cell> recorded){
        if(recorded.isEmpty())return 0;
        var slice=BuildingCellMap.copyOf(recorded).storageSlices().get(BuildingCellMap.section(sx,sy,sz));
        return slice==null?0:slice.size();
    }
    @FunctionalInterface public interface SectionReader {
        BuildingScene.Cell get(int localX,int localY,int localZ);
    }
    /** The reader returns null for excluded cells. Complete the clipped range without borrowing live world data. */
    public int acceptSection(SectionReader reader, BuildingScene.Cell replacement){
        Objects.requireNonNull(reader);
        return takeSection(reader, null, replacement);
    }
    /** Read one native local palette. The stable words and cells are owned by the recording;
     * only clipped coverage or an excluded state needs to be examined by local coordinate. */
    public int acceptPacked(int bits,long[] raw,int paletteSize,java.util.function.IntFunction<BuildingScene.Cell> resolve,BuildingScene.Cell replacement){
        if(!atSectionStart())throw new IllegalStateException("Not at start of capture section");
        var words=new BuildingPackedCapture(bits,raw);
        if(paletteSize<1 || paletteSize>(1<<bits))throw new IllegalArgumentException("Invalid section palette size");
        var palette=new BuildingScene.Cell[paletteSize];
        if(maxX-minX!=15 || maxY-minY!=15 || maxZ-minZ!=15){
            // An unsupported or protected state outside the selection must not influence this import.
            var resolved=new BitSet(paletteSize);
            int count=acceptSection((x,y,z)->{
                int id=words.at(x,y,z);
                if(id>=paletteSize)throw new IllegalArgumentException("Unknown section palette index");
                if(!resolved.get(id)){palette[id]=resolve.apply(id);resolved.set(id);}
                return palette[id];
            },replacement);
            packedSections++;
            return count;
        }
        var used=words.used(paletteSize);
        var kinds=new HashSet<BuildingScene.Cell>();
        for(int i=used.nextSetBit(0);i>=0;i=used.nextSetBit(i+1)){
            palette[i]=resolve.apply(i);
            kinds.add(palette[i]);
        }
        packedSections++;
        if(kinds.size()==1){
            var cell=kinds.iterator().next();
            return acceptUniform(cell,cell==null?null:replacement);
        }
        if(!kinds.contains(null)){
            var min=new BuildingScene.Pos(sx<<4,sy<<4,sz<<4);
            var slice=BuildingCellMap.Slice.captured(min,palette,words,kinds);
            copiedPackedSections++;
            storeSection(slice,replacement==null?slice:BuildingCellMap.Slice.uniform(min,replacement));
            nextSection();
            return 4096;
        }
        return acceptSection((x,y,z)->palette[words.at(x,y,z)],replacement);
    }
    /** A uniform null pair skips already owned or excluded positions; an air cell is explicit recorded air. */
    public int acceptUniform(BuildingScene.Cell original, BuildingScene.Cell replacement){
        if(original==null && replacement!=null)throw new IllegalArgumentException("Missing capture pair");
        return takeSection(null, original, replacement);
    }
    private int takeSection(SectionReader reader, BuildingScene.Cell uniform, BuildingScene.Cell replacement){
        if(!atSectionStart())throw new IllegalStateException("Not at start of capture section");
        int count=(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1);
        if(reader!=null || uniform!=null){
            var min=new BuildingScene.Pos(sx<<4,sy<<4,sz<<4);
            BuildingCellMap.Slice a,b;
            if(reader!=null && replacement==null && count==4096){
                a=BuildingCellMap.Slice.readFull(min,reader);
                b=a;
            }else if(reader==null && count==4096){
                a=BuildingCellMap.Slice.uniform(min,uniform);
                b=replacement==null || replacement.equals(uniform)?a:BuildingCellMap.Slice.uniform(min,replacement);
            }else{
                for(int lx=minX&15;lx<=(maxX&15);lx++)
                    for(int ly=minY&15;ly<=(maxY&15);ly++)
                        for(int lz=minZ&15;lz<=(maxZ&15);lz++){
                            int i=lx<<8|ly<<4|lz;
                            var cell=reader==null?uniform:reader.get(lx,ly,lz);
                            actual[i]=cell;
                            if(replacement!=null)selected[i]=cell==null?null:replacement;
                        }
                a=BuildingCellMap.Slice.compact(min,actual);
                b=replacement==null?a:BuildingCellMap.Slice.compact(min,selected);
                Arrays.fill(actual,null);
                if(replacement!=null)Arrays.fill(selected,null);
            }
            storeSection(a,b);
        }
        nextSection();
        return count;
    }
    private void storeSection(BuildingCellMap.Slice a, BuildingCellMap.Slice b){
        if(a.isEmpty())return;
        String key=BuildingCellMap.section(sx,sy,sz);
        actuals.put(key,a);if(a!=b)overrides.put(key,b);retainedBytes+=256+a.captureBytes()+(a==b?0:b.captureBytes());
    }
    private void nextSection(){
        completedSections++;
        if(sy<(box.max().y()>>4))sy++;
        else {sy=box.min().y()>>4;if(sz<(box.max().z()>>4))sz++;else{sz=box.min().z()>>4;if(sx<(box.max().x()>>4))sx++;else{complete=true;return;}}}
        startSection();
    }
    /** Does not publish or mark initialized. Callers retain revision/world checks. */
    public BuildingScene.Recording finish(BuildingScene.Recording recording,String card){
        if(!complete||finished)throw new IllegalStateException("Capture not ready or already consumed");
        if(!box.equals(recording.config().boxFor(card)))throw new IllegalArgumentException("Capture range changed");
        var original=BuildingCellMap.fromSlices(actuals);
        // Ordinary imports use exactly the same immutable slices for the original and the card.
        var selected=original;
        if(!overrides.isEmpty()){
            var replaced=new HashMap<>(actuals);
            replaced.putAll(overrides);
            selected=BuildingCellMap.fromSlices(replaced);
        }
        var result=recording.capture(card,original,selected);
        finished=true;actuals.clear();overrides.clear();return result;
    }
}

package com.reality.common.creator.building;

import java.util.*;
import java.util.stream.Stream;
import java.util.stream.IntStream;

/** Transient coverage for an observed section of a blank card. Unknown coordinates
 * mean air in that card, not a captured original-world value. Never persisted. */
final class BuildingProjectionCells extends AbstractMap<String,BuildingScene.Cell> {
    private static final BuildingScene.Cell AIR = new BuildingScene.Cell("minecraft:air");
    private final Map<String,BuildingScene.Cell> stored;
    private final BuildingScene.Box first, selected;
    private final int x, y, z, width, height, depth, size;

    // Projection descriptors compare immutable storage by identity. Transient air
    // wrappers can be recreated on chunk watch without invalidating unchanged slices.
    static boolean sameSource(Map<String,BuildingScene.Cell> a, Map<String,BuildingScene.Cell> b) {
        return a == b || a instanceof BuildingProjectionCells left && b instanceof BuildingProjectionCells right
                && left.stored == right.stored && left.x == right.x && left.y == right.y && left.z == right.z
                && Objects.equals(left.first,right.first) && Objects.equals(left.selected,right.selected);
    }
    /** A blank entry and a blank result may express the same air coverage using
     * different boxes in the wrapper. Only difference calculation may collapse
     * these descriptions; cache identity and original-world values stay intact. */
    static boolean sameCoverage(Map<String,BuildingScene.Cell> a, Map<String,BuildingScene.Cell> b) {
        if(sameSource(a,b))return true;
        if(!(a instanceof BuildingProjectionCells left) || !(b instanceof BuildingProjectionCells right)
                || left.stored != right.stored || left.x != right.x || left.y != right.y || left.z != right.z
                || left.size != right.size)return false;
        return left.size == 4096 || positionMask(left).equals(positionMask(right));
    }
    static int sourceHash(Map<String,BuildingScene.Cell> source) {
        return source instanceof BuildingProjectionCells cells
                ? Objects.hash(System.identityHashCode(cells.stored),cells.x,cells.y,cells.z,cells.first,cells.selected)
                : System.identityHashCode(source);
    }

    /** Prove complete coverage only for our immutable, section-bound descriptors. */
    static boolean fullSection(Map<String,BuildingScene.Cell> source,BuildingScene.Pos section){
        if(source.size()!=4096)return false;
        if(source instanceof BuildingProjectionCells cells)return cells.x==(section.x()<<4)
                &&cells.y==(section.y()<<4)&&cells.z==(section.z()<<4);
        return source instanceof BuildingCellMap.Slice slice&&slice.inSection(section);
    }

    /** Exact constant overlay; partial missing cells use the caller's explicit default.
     * A foreign map or mixed palette cannot enter the shortcut. */
    static BuildingScene.Cell uniform(Map<String,BuildingScene.Cell> source,BuildingScene.Pos section,BuildingScene.Cell fallback){
        if(source.isEmpty())return fallback;
        if(!(source instanceof BuildingCellMap.Slice slice))return null;
        var kinds=slice.kinds();if(kinds.size()!=1)return null;
        if(!slice.inSection(section))return null;
        var cell=kinds.iterator().next();
        return source.size()==4096||cell.equals(fallback)?cell:null;
    }

    /** Exact identity proof for an authored card's single layer. The coverage
     * wrapper may add implicit air, but cannot carry another layer's data. */
    static boolean singleLayer(Map<String,BuildingScene.Cell> original,Map<String,BuildingScene.Cell> first,
            BuildingScene.Box bounds,boolean empty){
        return original==first||empty&&original instanceof BuildingProjectionCells coverage
                &&coverage.stored==first&&bounds.equals(coverage.first)&&coverage.selected==null;
    }
    static boolean supportsLocal(Map<String,BuildingScene.Cell> source,BuildingScene.Pos section){
        if(source.isEmpty())return true;
        if(source instanceof BuildingCellMap.Slice slice)return slice.inSection(section);
        return source instanceof BuildingProjectionCells coverage&&coverage.x==(section.x()<<4)
                &&coverage.y==(section.y()<<4)&&coverage.z==(section.z()<<4)&&supportsLocal(coverage.stored,section);
    }

    /** Clip the owned result in contiguous y rows; no scan for interior sections. */
    static void clip(BuildingScene.Cell[] cells,BuildingScene.Pos section,BuildingScene.Box bounds){
        int x=section.x()<<4,y=section.y()<<4,z=section.z()<<4;
        int minX=Math.max(0,bounds.min().x()-x),maxX=Math.min(15,bounds.max().x()-x);
        int minY=Math.max(0,bounds.min().y()-y),maxY=Math.min(15,bounds.max().y()-y);
        int minZ=Math.max(0,bounds.min().z()-z),maxZ=Math.min(15,bounds.max().z()-z);
        if(minX>maxX||minY>maxY||minZ>maxZ){Arrays.fill(cells,null);return;}
        if(minX==0&&maxX==15&&minY==0&&maxY==15&&minZ==0&&maxZ==15)return;
        for(int lx=0;lx<16;lx++)for(int lz=0;lz<16;lz++){
            int row=lx<<8|lz<<4;
            if(lx<minX||lx>maxX||lz<minZ||lz>maxZ)Arrays.fill(cells,row,row+16,null);
            else{Arrays.fill(cells,row,row+minY,null);Arrays.fill(cells,row+maxY+1,row+16,null);}
        }
    }

    /** Owned x/z/y array for trusted immutable slices. Unsupported maps retain the generic visitor. */
    static BuildingScene.Cell[] localCells(Map<String,BuildingScene.Cell> source,BuildingScene.Pos section){
        if(source.isEmpty())return new BuildingScene.Cell[4096];
        if(source instanceof BuildingProjectionCells coverage){
            if((section.x()<<4)!=coverage.x||(section.y()<<4)!=coverage.y||(section.z()<<4)!=coverage.z)return null;
            if(coverage.size==4096&&coverage.stored instanceof BuildingCellMap.Slice slice)return slice.localCells(section,AIR);
            var cells=localCells(coverage.stored,section);if(cells==null)return null;
            if(coverage.size==4096){for(int i=0;i<4096;i++)if(cells[i]==null)cells[i]=AIR;return cells;}
            var mask=new BitSet(4096);coverage.addBox(mask,coverage.first);coverage.addBox(mask,coverage.selected);
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))if(cells[i]==null)cells[i]=AIR;
            return cells;
        }
        return source instanceof BuildingCellMap.Slice slice?slice.localCells(section):null;
    }

    /** Section-local x/z/y bit order matches the platform section packet layout.
     * Implicit air adds row ranges directly, without creating coordinates or keys. */
    static BitSet positionMask(Map<String,BuildingScene.Cell> source) {
        if(source.size()==4096){var full=new BitSet(4096);full.set(0,4096);return full;}
        if(source instanceof BuildingCellMap.Slice slice)return slice.positionMask();
        if(source instanceof BuildingProjectionCells coverage){
            var mask=positionMask(coverage.stored);
            coverage.addBox(mask,coverage.first);
            coverage.addBox(mask,coverage.selected);
            return mask;
        }
        var mask=new BitSet(4096);
        for(String key:source.keySet()){
            var pos=BuildingScene.Pos.parse(key);
            mask.set((pos.x()&15)<<8|(pos.z()&15)<<4|(pos.y()&15));
        }
        return mask;
    }

    private void addBox(BitSet mask,BuildingScene.Box box){
        if(box==null)return;
        int minX=Math.max(x,box.min().x()),maxX=Math.min(x+width-1,box.max().x());
        int minY=Math.max(y,box.min().y()),maxY=Math.min(y+height-1,box.max().y());
        int minZ=Math.max(z,box.min().z()),maxZ=Math.min(z+depth-1,box.max().z());
        if(minX>maxX||minY>maxY||minZ>maxZ)return;
        for(int bx=minX;bx<=maxX;bx++)for(int bz=minZ;bz<=maxZ;bz++){
            int row=((bx-x)<<8)|((bz-z)<<4);
            mask.set(row+minY-y,row+maxY-y+1);
        }
    }

    static Map<String,BuildingScene.Cell> cover(Map<String,BuildingScene.Cell> stored,
            BuildingScene.Pos section, BuildingScene.Box first, BuildingScene.Box selected) {
        if(stored.size()==4096)return stored;
        var result = new BuildingProjectionCells(stored, section, first, selected);
        return result.size == stored.size() ? stored : result;
    }

    private BuildingProjectionCells(Map<String,BuildingScene.Cell> stored, BuildingScene.Pos section,
            BuildingScene.Box first, BuildingScene.Box selected) {
        this.stored = stored; this.first = first; this.selected = selected;
        x = section.x() << 4; y = section.y() << 4; z = section.z() << 4;
        width=Math.min(16,30_000_001-x);height=Math.min(16,2048-y);depth=Math.min(16,30_000_001-z);
        var local = new BuildingScene.Box(new BuildingScene.Pos(x,y,z),new BuildingScene.Pos(Math.min(30_000_000,x+15),Math.min(2047,y+15),Math.min(30_000_000,z+15)));
        int covered = volume(local,first) + volume(local,selected) - volume(intersection(local,first),selected);
        int existing = 0;
        var existingPositions = stored instanceof BuildingCellMap.Slice slice ? slice.positionMask(section) : null;
        if (existingPositions != null) {
            // The immutable slice retains parsed coordinates across observations.
            // Count overlap by rectangle rows instead of reparsing every key.
            var coverage = new BitSet(4096);
            addBox(coverage,first);
            addBox(coverage,selected);
            existingPositions.and(coverage);
            existing = existingPositions.cardinality();
        } else {
            for (String key : stored.keySet()) {
                var pos = BuildingScene.Pos.parse(key);
                if (pos.key().equals(key) && covered(pos)) existing++;
            }
        }
        size = stored.size() + covered - existing;
    }

    private static BuildingScene.Box intersection(BuildingScene.Box a, BuildingScene.Box b) {
        if (a == null || b == null) return null;
        int x=Math.max(a.min().x(),b.min().x()),y=Math.max(a.min().y(),b.min().y()),z=Math.max(a.min().z(),b.min().z());
        int endX=Math.min(a.max().x(),b.max().x()),endY=Math.min(a.max().y(),b.max().y()),endZ=Math.min(a.max().z(),b.max().z());
        return x>endX||y>endY||z>endZ ? null : new BuildingScene.Box(new BuildingScene.Pos(x,y,z),new BuildingScene.Pos(endX,endY,endZ));
    }
    private static int volume(BuildingScene.Box a, BuildingScene.Box b) { var box=intersection(a,b);return box==null?0:(int)box.volume(); }
    private boolean covered(BuildingScene.Pos pos) { return first!=null&&first.contains(pos)||selected!=null&&selected.contains(pos); }
    private BuildingScene.Pos position(int index) { return new BuildingScene.Pos(x+index/(height*depth),y+index/depth%height,z+index%depth); }
    @Override public int size() { return size; }
    @Override public BuildingScene.Cell get(Object key) {
        var actual=stored.get(key);if(actual!=null)return actual;
        if(!(key instanceof String text))return null;
        var pos=BuildingScene.Pos.parse(text);
        return pos.x()>=x&&pos.x()<x+16&&pos.y()>=y&&pos.y()<y+16&&pos.z()>=z&&pos.z()<z+16
                &&pos.key().equals(text)&&covered(pos)?AIR:null;
    }
    @Override public Set<Entry<String,BuildingScene.Cell>> entrySet() {
        return new AbstractSet<>() {
            @Override public int size() { return size; }
            @Override public Iterator<Entry<String,BuildingScene.Cell>> iterator() {
                return Stream.concat(stored.entrySet().stream(), IntStream.range(0,width*height*depth).mapToObj(BuildingProjectionCells.this::position)
                        .filter(BuildingProjectionCells.this::covered).map(BuildingScene.Pos::key).filter(key->!stored.containsKey(key))
                        .map(key->Map.entry(key,AIR))).iterator();
            }
        };
    }
}

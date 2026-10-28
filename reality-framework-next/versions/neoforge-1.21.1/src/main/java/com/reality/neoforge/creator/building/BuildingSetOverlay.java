package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import java.util.*;
import java.util.stream.Stream;

/** Sparse mutable edits over a lazy immutable membership view. */
final class BuildingSetOverlay extends AbstractSet<BlockPos> {
    private final Set<BlockPos> base,added=new HashSet<>(),removed=new HashSet<>();
    BuildingSetOverlay(Set<BlockPos> base){this.base=base;}
    @Override public boolean contains(Object p){return added.contains(p)||!removed.contains(p)&&base.contains(p);}
    @Override public boolean add(BlockPos p){boolean old=contains(p);removed.remove(p);if(!base.contains(p))added.add(p.immutable());return !old;}
    @Override public boolean remove(Object p){boolean old=contains(p);added.remove(p);if(base.contains(p))removed.add(((BlockPos)p).immutable());return old;}
    @Override public int size(){return base.size()+added.size()-removed.size();}
    @Override public Iterator<BlockPos> iterator(){return Stream.concat(base.stream().filter(p->!removed.contains(p)),added.stream()).iterator();}
}

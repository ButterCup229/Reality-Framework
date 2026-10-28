package com.reality.neoforge.client.peek;

import com.reality.core.realityobject.*;
import java.util.*;

/** Pure dependency comparisons. No world scans, GL calls or speculative meshes. */
final class PeekAppearanceChanges {
    private PeekAppearanceChanges() {}
    static <K,V> Set<K> changedKeys(Map<K,V> before,Map<K,V> after){
        var keys=new HashSet<>(before.keySet());keys.addAll(after.keySet());
        keys.removeIf(key->Objects.equals(before.get(key),after.get(key)));
        return Set.copyOf(keys);
    }
    static List<SpatialBounds> changedObjects(List<RealityObjectDefinition> before,List<RealityObjectDefinition> after){
        if(before.equals(after))return List.of();
        var old=new HashMap<RealityObjectId,RealityObjectDefinition>();before.forEach(o->old.put(o.id(),o));
        var bounds=new LinkedHashSet<SpatialBounds>();
        for(var object:after){var previous=old.remove(object.id());if(!object.equals(previous)){if(previous!=null)bounds.add(previous.getWorldBounds());bounds.add(object.getWorldBounds());}}
        old.values().forEach(object->bounds.add(object.getWorldBounds()));return List.copyOf(bounds);
    }
    static boolean touchesHalo(int x,int y,int z,SpatialBounds bounds){
        // PeekMesh samples [origin-1, origin+16], including the cross-section face/light halo.
        return bounds.maxX()>x-1&&bounds.minX()<x+17&&bounds.maxY()>y-1&&bounds.minY()<y+17&&bounds.maxZ()>z-1&&bounds.minZ()<z+17;
    }
}

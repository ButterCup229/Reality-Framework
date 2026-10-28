package com.reality.neoforge.client.resource;

import com.reality.core.creator.appearance.VisualAssetReference;
import java.util.*;

/** Pure reference accounting. Tracking another copy of the same body is not another load. */
final class PublishedEntityTextureReferences {
    private final Map<UUID,Set<VisualAssetReference>> normal=new LinkedHashMap<>();
    private final Map<VisualAssetReference,Integer> counts=new HashMap<>();
    private Set<VisualAssetReference> peek=Set.of(),combined=Set.of();

    boolean projection(UUID entity,VisualAssetReference reference){
        return projectionAll(entity,reference==null?Set.of():Set.of(reference));
    }
    boolean projectionAll(UUID entity,Collection<VisualAssetReference> references){
        Objects.requireNonNull(entity);
        var next=new HashSet<VisualAssetReference>();
        for(var ref:references)if(ref!=null&&Set.of(VisualAssetReference.ENTITY_TEXTURE,VisualAssetReference.PLAYER_SKIN).contains(ref.category()))next.add(ref);
        var previous=normal.getOrDefault(entity,Set.of());if(previous.equals(next))return false;
        normal.remove(entity);previous.forEach(this::release);
        if(!next.isEmpty()){
            if(normal.size()>=4096){var first=normal.keySet().iterator().next();normal.remove(first).forEach(this::release);}
            normal.put(entity,Set.copyOf(next));next.forEach(ref->counts.merge(ref,1,Integer::sum));
        }
        return refresh();
    }
    boolean peek(Collection<VisualAssetReference> references){
        var next=new HashSet<VisualAssetReference>();
        for(var ref:references)if(ref!=null&&Set.of(VisualAssetReference.ENTITY_TEXTURE,VisualAssetReference.PLAYER_SKIN).contains(ref.category()))next.add(ref);
        if(next.equals(peek))return false;peek=Set.copyOf(next);return refresh();
    }
    boolean clearNormal(){normal.clear();counts.clear();return refresh();}
    void clear(){normal.clear();counts.clear();peek=Set.of();combined=Set.of();}
    Set<VisualAssetReference> combined(){return combined;}
    private void release(VisualAssetReference ref){int count=counts.get(ref);if(count==1)counts.remove(ref);else counts.put(ref,count-1);}
    private boolean refresh(){var next=new HashSet<>(counts.keySet());next.addAll(peek);if(next.equals(combined))return false;combined=Set.copyOf(next);return true;}
}

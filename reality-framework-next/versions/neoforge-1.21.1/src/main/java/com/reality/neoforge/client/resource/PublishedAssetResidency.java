package com.reality.neoforge.client.resource;

import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import java.util.*;
import java.util.function.Predicate;

/** Pure bounded atlas residency plan. Unloading a block revokes usage, not its cached pixels.
 * Active assets win; still-authorised inactive assets use the remaining budget. */
final class PublishedAssetResidency {
    record Key(String category,String hash,int width,int height) {
        static Key of(VisualAssetReference ref){return new Key(ref.category(),ref.hash(),ref.width(),ref.height());}
    }
    record Plan(Set<VisualAssetReference> references,Set<Key> keys){}
    static Plan plan(Collection<VisualAssetReference> wanted,Collection<VisualAssetReference> previous,Predicate<VisualAssetReference> authorised){
        com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(wanted);
        var selected=new LinkedHashMap<Key,VisualAssetReference>();var hashes=new HashMap<String,VisualAssetReference>();
        long pixels=0;
        var ordered=Comparator.comparing(VisualAssetReference::hash).thenComparing(VisualAssetReference::category).thenComparing(VisualAssetReference::resource);
        for(var group:List.of(wanted.stream().sorted(ordered).toList(),previous.stream().sorted(ordered).toList()))for(var ref:group){
            if(!authorised.test(ref))continue;var key=Key.of(ref);if(selected.containsKey(key))continue;
            var dimension=hashes.get(ref.hash());
            if(dimension!=null&&(dimension.width()!=ref.width()||dimension.height()!=ref.height()))continue;
            if(dimension==null){
                long area=(long)ref.width()*ref.height();
                if(hashes.size()>=com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSETS||pixels+area>com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSET_PIXELS)continue;
                hashes.put(ref.hash(),ref);pixels+=area;
            }
            selected.put(key,ref);
        }
        return new Plan(Set.copyOf(selected.values()),Set.copyOf(selected.keySet()));
    }
    static Set<Key> keys(Collection<VisualAssetReference> refs){var keys=new HashSet<Key>();refs.forEach(ref->keys.add(Key.of(ref)));return Set.copyOf(keys);}
    /** Offered bytes are not proof that a native bake completed successfully. */
    static boolean canReuse(Set<Key> next,Collection<VisualAssetReference> offered,Set<Key> baked,boolean atlasPopulated){
        // An empty ready map after a failed unload does not prove that the native atlas
        // is empty. It still needs one successful cleanup reload.
        return (!next.isEmpty()||!atlasPopulated)&&next.equals(keys(offered))&&baked.containsAll(next);
    }
    static boolean authorised(VisualAssetReference ref,ResourceManifest active,ResourceManifestCompletion.Snapshot settled){
        if(active==null||settled==null)return false;
        var id=ResourceId.parse(ref.resource());var current=active.find(id).orElse(null);
        var verified=settled.manifest().find(id).orElse(null);
        return current!=null&&verified!=null&&current.hash().equals(ref.hash())&&verified.hash().equals(ref.hash())
                &&settled.availableIds().contains(id);
    }
    private PublishedAssetResidency(){}
}

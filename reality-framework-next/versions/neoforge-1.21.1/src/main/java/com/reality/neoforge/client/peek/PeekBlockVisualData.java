package com.reality.neoforge.client.peek;

import com.reality.neoforge.mixin.client.PeekChestAccess;
import com.reality.neoforge.mixin.client.PeekLidAccess;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.WeakHashMap;

/** Only data already sent to this client. No inventory query, world insertion or ticking. */
final class PeekBlockVisualData {
    private static final WeakHashMap<BlockEntity,Long> updated=new WeakHashMap<>();
    static void sync(BlockEntity copy,BlockEntity source,long tick){
        if(source==null||source.getType()!=copy.getType())return;
        var last=updated.get(copy);
        if(last==null||tick<last||tick-last>=10){
            copy.loadWithComponents(source.getUpdateTag(source.getLevel().registryAccess()),source.getLevel().registryAccess());
            updated.put(copy,tick);
        }
        if(copy instanceof PeekChestAccess destination&&source instanceof PeekChestAccess origin){
            var lid=destination.reality$lid();var actual=origin.reality$lid();
            ((PeekLidAccess)lid).reality$oldOpenness(actual.getOpenness(0));
            ((PeekLidAccess)lid).reality$openness(actual.getOpenness(1));
        }
    }
    private PeekBlockVisualData(){}
}

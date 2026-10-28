package com.reality.neoforge.client.peek;
import com.reality.neoforge.network.peek.PeekProjectionPayload;
import net.minecraft.world.entity.*;
import java.util.*;
final class PeekEquipmentScope implements AutoCloseable {
    private final List<PeekItemScope> scopes=new ArrayList<>();
    PeekEquipmentScope(Entity copy,Map<String,PeekProjectionPayload.ItemVisual> equipment){
        if(copy instanceof LivingEntity living)for(var e:equipment.entrySet()){var stack=living.getItemBySlot(EquipmentSlot.byName(e.getKey()));if(com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).isPresent())scopes.add(new PeekItemScope(stack,e.getValue()));}
    }
    @Override public void close(){for(int i=scopes.size()-1;i>=0;i--)scopes.get(i).close();}
}

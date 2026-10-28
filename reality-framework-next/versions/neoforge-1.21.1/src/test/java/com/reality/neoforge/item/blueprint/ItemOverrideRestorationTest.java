package com.reality.neoforge.item.blueprint;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ItemOverrideRestorationTest {
    private CompoundTag editorOnly(){var data=new CompoundTag();data.putString(BlueprintItem.BLUEPRINT_KEY,UUID.randomUUID().toString());data.putBoolean("reality:item_configuration_identity",true);data.putBoolean("reality:individual",true);data.putUUID("reality:holder_id",UUID.randomUUID());return data;}
    @Test void editorOnlyIdentityCanReturnToStackingWithoutChangingInput(){
        var data=editorOnly();var before=data.copy();var clean=BlueprintItemOverrides.restoredStackableData(data,false,false,false).orElseThrow();
        assertEquals(before,data);assertEquals(1,clean.size());assertEquals(data.getString(BlueprintItem.BLUEPRINT_KEY),clean.getString(BlueprintItem.BLUEPRINT_KEY));
    }
    @Test void existingIndependentIdentityIsNotClaimedByEditor(){var data=editorOnly();data.remove("reality:item_configuration_identity");assertTrue(BlueprintItemOverrides.restoredStackableData(data,false,false,false).isEmpty());}
    @Test void liveCapabilitiesDamageWaitsAndReferencesKeepIdentity(){
        var data=editorOnly();assertTrue(BlueprintItemOverrides.restoredStackableData(data,true,false,false).isEmpty());assertTrue(BlueprintItemOverrides.restoredStackableData(data,false,true,false).isEmpty());assertTrue(BlueprintItemOverrides.restoredStackableData(data,false,false,true).isEmpty());
        data.putString(BlueprintItemOverrides.REFERENCE,"a".repeat(64));assertTrue(BlueprintItemOverrides.restoredStackableData(data,false,false,false).isEmpty());
    }
    @Test void realOrUnknownDataCannotBeDiscardedToForceStacking(){
        for(String key:new String[]{"reality:variables","reality:canvas_timers","anothermod:data"}){
            var data=editorOnly();data.putInt(key,7);var before=data.copy();assertTrue(BlueprintItemOverrides.restoredStackableData(data,false,false,false).isEmpty());assertEquals(before,data);
        }
        var data=editorOnly();var values=new CompoundTag();values.putDouble("test:energy",19);data.put("reality:variables",values);assertTrue(BlueprintItemOverrides.restoredStackableData(data,false,false,false).isEmpty());
        data.put("reality:variables",new CompoundTag());assertEquals(1,BlueprintItemOverrides.restoredStackableData(data,false,false,false).orElseThrow().size());
    }
}

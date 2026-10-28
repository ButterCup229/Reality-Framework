package com.reality.neoforge.holder;

import com.reality.core.creator.effect.CanvasStatusPresentation;
import com.reality.core.holder.TemporaryModifier;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class StatusPresentationDataTest {
    @Test void optionalNbtMetadataRoundTripsAndMalformedDataFailsClosed(){
        var tag=new CompoundTag();assertNull(StatusPresentationData.read(tag));
        var p=new CanvasStatusPresentation(true,"名字","说明","texture:custom:textures/gui/status.png");StatusPresentationData.write(tag,p);assertEquals(p,StatusPresentationData.read(tag));
        StatusPresentationData.write(tag,null);assertFalse(tag.contains("presentation"));tag.putString("presentation","not-an-object");assertThrows(IllegalArgumentException.class,()->StatusPresentationData.read(tag));
    }
    @Test void physicalModifierNbtPreservesIconDescriptionAndVisibility(){
        var p=new CanvasStatusPresentation(false,"隐藏","不改变效果","item:minecraft:apple");var modifier=new TemporaryModifier("test:status","test:value",2,50,null,p);var tag=new CompoundTag();
        TemporaryModifierData.write(tag,List.of(modifier));assertEquals(List.of(modifier),TemporaryModifierData.read(tag));
    }
}

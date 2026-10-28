package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import net.minecraft.world.entity.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlueprintEntityBodyTest {
    private static final EntityBlueprint.SharedBody BODY=new EntityBlueprint.SharedBody("custom",2,3);
    @Test void zeroAndInvalidNativeDimensionsUseFiniteDefaultEyeAndAttachments(){
        for(float invalid:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY,Float.MIN_VALUE}){
            var old=new EntityDimensions(invalid,invalid,0,EntityAttachments.createDefault(0,0),true);
            var result=BlueprintEntityBody.resize(old,BODY);var fallback=EntityDimensions.scalable(2,3);
            assertEquals(2,result.width());assertEquals(3,result.height());assertTrue(result.fixed());assertEquals(fallback.eyeHeight(),result.eyeHeight());
            for(var type:EntityAttachment.values()){
                var value=result.attachments().getClamped(type,0,0);assertTrue(Double.isFinite(value.x)&&Double.isFinite(value.y)&&Double.isFinite(value.z));
                assertEquals(fallback.attachments().getClamped(type,0,0),value);
            }
        }
    }
    @Test void validNativeProportionsArePreservedAndInvalidEyeGetsSafeFallback(){
        var original=EntityDimensions.scalable(1,2).withEyeHeight(1.6f);var result=BlueprintEntityBody.resize(original,BODY);
        assertEquals(2.4,result.eyeHeight(),.0001);assertFalse(result.fixed());
        for(var type:EntityAttachment.values())assertEquals(original.attachments().getClamped(type,0,0).multiply(2,1.5,2),result.attachments().getClamped(type,0,0));
        var badEye=new EntityDimensions(1,2,Float.NaN,original.attachments(),false);
        assertEquals(EntityDimensions.scalable(2,3).eyeHeight(),BlueprintEntityBody.resize(badEye,BODY).eyeHeight());
    }
}

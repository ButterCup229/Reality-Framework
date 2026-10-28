package com.reality.common.creator.editor;


import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EditorSkinPreviewRequestTest {
    @Test void validatesReadOnlyIdentityAndFiniteCamera(){
        var p=com.reality.common.creator.schema.CreatorJson.JSON.fromJson("{\"source\":\"ysm\",\"model\":\"model_a\",\"texture\":\"default\",\"yaw\":25,\"pitch\":8,\"zoom\":1}",EditorSkinPreviewRequest.class);
        assertEquals("",p.player());assertEquals("model_a",p.model());
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("fixed_player","@a","","",0,0,1));
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("fixed_player","","","",0,0,1));
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("ysm","","bad\nmodel","default",0,0,1));
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("original","","","",Double.NaN,0,1));
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("original","","","",0,81,1));
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("original","","","",0,0,4));
        assertEquals("",p.known());assertFalse(p.animated());
        assertThrows(IllegalArgumentException.class,()->new EditorSkinPreviewRequest("original","","","default",0,0,1,false,"bad"));
        assertEquals("a".repeat(64),new EditorSkinPreviewRequest("original","","","default",0,0,1,true,"a".repeat(64)).known());
    }
}

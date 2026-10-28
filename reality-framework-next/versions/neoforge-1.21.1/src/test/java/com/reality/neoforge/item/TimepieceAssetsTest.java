package com.reality.neoforge.item;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TimepieceAssetsTest {
    private JsonObject read(String path) {
        var stream=getClass().getResourceAsStream("/assets/reality/"+path);
        assertNotNull(stream,path);
        try(var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)){return JsonParser.parseReader(reader).getAsJsonObject();}
        catch(java.io.IOException e){throw new AssertionError(e);}
    }
    @Test void allAnimationTargetsExistAndResourcesMatchRenderer() {
        var geo=read("geo/item/timepiece.geo.json").getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        Set<String> names=new HashSet<>();
        geo.getAsJsonArray("bones").forEach(b->assertTrue(names.add(b.getAsJsonObject().get("name").getAsString()),"unique bones"));
        geo.getAsJsonArray("bones").forEach(b->{var o=b.getAsJsonObject();if(o.has("parent"))assertTrue(names.contains(o.get("parent").getAsString()));});
        var clips=read("animations/item/timepiece.animation.json").getAsJsonObject("animations");
        for(String name:List.of("open","close","activate","idle_open","idle_closed","core_spin")){
            var clip=clips.getAsJsonObject("animation.timepiece."+name);assertNotNull(clip,name);
            clip.getAsJsonObject("bones").keySet().forEach(b->assertTrue(names.contains(b),b));
        }
        assertNotNull(getClass().getResource("/assets/reality/textures/item/timepiece.png"));
        var model=read("models/item/timepiece.json");assertEquals("builtin/entity",model.get("parent").getAsString());
        for(String hand:List.of("firstperson_lefthand","firstperson_righthand","thirdperson_lefthand","thirdperson_righthand"))
            assertNotNull(model.getAsJsonObject("display").get(hand),hand);
    }
}

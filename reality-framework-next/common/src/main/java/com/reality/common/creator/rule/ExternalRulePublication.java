package com.reality.common.creator.rule;

import com.reality.common.creator.authoring.ExternalBoardComponents;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Upload content and toggle execution are independent operations. */
public final class ExternalRulePublication {
    public static UUID identity(String board){return UUID.nameUUIDFromBytes(("reality:external-rule:"+board).getBytes(StandardCharsets.UTF_8));}
    public static JsonObject prepareUpload(JsonObject state,String board,ExternalRuleStore.Catalog live){
        var copy=state.deepCopy();var matches=boards(copy).stream().filter(b->board.equals(text(b,"id"))).toList();
        if(matches.size()!=1)throw new IllegalArgumentException("上传画板不存在或身份重复");
        var id=identity(board);
        boolean enabled=live.rules().stream().anyMatch(r->r.id().equals(id)&&r.enabled())
                ||live.views().stream().anyMatch(r->r.id().equals(id)&&r.enabled())
                ||live.behaviors().stream().anyMatch(r->r.id().equals(id)&&r.enabled())
                ||live.inventories().stream().anyMatch(r->r.id().equals(id)&&r.enabled());
        matches.getFirst().addProperty("enabled",enabled);
        return copy;
    }
    /** Match by stable authoring identity, never by the editable display name. */
    public static void attachBoardIds(JsonObject catalog,JsonObject state){
        var ids=new HashMap<String,String>();for(var b:boards(state)){String id=text(b,"id");if(!id.isBlank()){ids.put("external:"+identity(id),id);ids.put("content:"+UUID.nameUUIDFromBytes(("reality:external-content:"+id).getBytes(StandardCharsets.UTF_8)),id);}}
        var entries=new HashMap<String,String>();
        for(var b:boards(state))try{for(var part:ExternalBoardComponents.split(b))try{
            String entry=ExternalBoardComponents.entry(part),id=ExternalBoardComponents.identity(b,entry);
            for(String key:List.of("external:"+identity(id),"content:"+UUID.nameUUIDFromBytes(("reality:external-content:"+id).getBytes(StandardCharsets.UTF_8)))){ids.put(key,text(b,"id"));entries.put(key,entry);}
        }catch(IllegalArgumentException ignored){/* unfinished connected draft */}}catch(IllegalArgumentException ignored){/* malformed draft does not hide stored rules */}
        for(var raw:catalog.getAsJsonArray("rules")){var row=raw.getAsJsonObject();var board=ids.get(text(row,"id"));if(board!=null)row.addProperty("boardId",board);var entry=entries.get(text(row,"id"));if(entry!=null)row.addProperty("entryId",entry);}
    }
    private static List<JsonObject> boards(JsonObject state){
        if(state==null||!state.has("privateContent"))return List.of();
        var content=state.getAsJsonObject("privateContent");if(!content.has("studio"))return List.of();
        var studio=content.getAsJsonObject("studio");if(!studio.has("canvas"))return List.of();
        var canvas=studio.getAsJsonObject("canvas");if(!canvas.has("boards"))return List.of();
        return canvas.getAsJsonArray("boards").asList().stream().map(JsonElement::getAsJsonObject).toList();
    }
    private static String text(JsonObject value,String key){return value.has(key)?value.get(key).getAsString():"";}
    private ExternalRulePublication(){}
}

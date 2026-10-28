package com.reality.common.creator.authoring;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Select a disconnected rule without changing the author's board or its neighbours. */
public final class ExternalBoardComponents {
    public record Selection(JsonObject state,String boardId,String entryId) {}
    public static List<JsonObject> split(JsonObject board) {
        var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");
        var links=new LinkedHashMap<String,Set<String>>();
        for(var raw:nodes){String id=text(raw.getAsJsonObject(),"id");if(links.put(id,new LinkedHashSet<>())!=null)throw new IllegalArgumentException("重复卡片身份");}
        for(var raw:edges){var e=raw.getAsJsonObject();link(links,text(e,"from"),text(e,"to"));}
        for(var raw:nodes){var n=raw.getAsJsonObject();for(String key:List.of("parentId","effectHostId"))if(n.has(key)&&!n.get(key).isJsonNull())link(links,text(n,"id"),text(n,key));}
        var groups=new HashMap<String,String>();for(var raw:nodes){var n=raw.getAsJsonObject();String group=text(n,"groupId");if(text(n,"type").equals("object")&&!group.isEmpty()){String previous=groups.put(group,text(n,"id"));if(previous!=null)link(links,previous,text(n,"id"));}}
        var seen=new HashSet<String>();var result=new ArrayList<JsonObject>();
        for(String start:links.keySet()){
            if(seen.contains(start))continue;var ids=new HashSet<String>();var todo=new ArrayDeque<String>();todo.add(start);
            while(!todo.isEmpty()){String id=todo.remove();if(!ids.add(id))continue;seen.add(id);todo.addAll(links.get(id));}
            var part=new JsonObject();for(var field:board.entrySet())if(!Set.of("nodes","edges").contains(field.getKey()))part.add(field.getKey(),field.getValue().deepCopy());
            var selected=new JsonArray();for(var n:nodes)if(ids.contains(text(n.getAsJsonObject(),"id")))selected.add(n.deepCopy());
            var selectedEdges=new JsonArray();for(var e:edges)if(ids.contains(text(e.getAsJsonObject(),"from"))&&ids.contains(text(e.getAsJsonObject(),"to")))selectedEdges.add(e.deepCopy());
            part.add("nodes",selected);part.add("edges",selectedEdges);result.add(part);
        }
        return List.copyOf(result);
    }
    private static void link(Map<String,Set<String>> links,String from,String to){
        if(!links.containsKey(from)||!links.containsKey(to))throw new IllegalArgumentException("连线或挂载指向不存在的卡片");
        links.get(from).add(to);links.get(to).add(from);
    }
    public static String entry(JsonObject part){
        var incoming=new HashSet<String>();for(var raw:part.getAsJsonArray("edges"))incoming.add(text(raw.getAsJsonObject(),"to"));
        var roots=part.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(n->!incoming.contains(text(n,"id"))&&text(n,"parentId").isEmpty()&&text(n,"effectHostId").isEmpty()).toList();
        if(roots.size()!=1||!text(roots.getFirst(),"type").equals("object")||roots.getFirst().has("entry")&&!roots.getFirst().get("entry").getAsBoolean())
            throw new IllegalArgumentException("每条独立规则需要一个对象入口；同一连通流程不能合并多个入口");
        return text(roots.getFirst(),"id");
    }
    public static String identity(JsonObject board,String entry){
        String primary=text(board,"primaryEntryId");
        if(primary.isEmpty()){
            var incoming=new HashSet<String>();for(var e:board.getAsJsonArray("edges"))incoming.add(text(e.getAsJsonObject(),"to"));
            for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(text(n,"type").equals("object")&&!incoming.contains(text(n,"id"))&&(!n.has("entry")||n.get("entry").getAsBoolean())){primary=text(n,"id");break;}}
        }
        String id=text(board,"id");return entry.equals(primary)?id:UUID.nameUUIDFromBytes(("reality:board-component:"+id+":"+entry).getBytes(StandardCharsets.UTF_8)).toString();
    }
    public static Selection select(JsonObject state,String boardId,String entryId){
        JsonObject board=null;for(var raw:boards(state)){var b=raw.getAsJsonObject();if(boardId.equals(text(b,"id"))){if(board!=null)throw new IllegalArgumentException("重复画板身份");board=b;}}
        if(board==null)throw new IllegalArgumentException("画板不存在");
        var parts=split(board);JsonObject selected=null;
        if(entryId==null||entryId.isBlank()){
            if(parts.size()!=1)throw new IllegalArgumentException("此画板有多条独立规则，请先选中要操作的规则卡片");selected=parts.getFirst();entryId=entry(selected);
        }else for(var part:parts)for(var n:part.getAsJsonArray("nodes"))if(entryId.equals(text(n.getAsJsonObject(),"id")))selected=part;
        if(selected==null||!entry(selected).equals(entryId))throw new IllegalArgumentException("独立规则入口不存在或连线已改变，请重新选择");
        String identity=identity(board,entryId);var copy=state.deepCopy();var target=boards(copy);
        for(var raw:selected.getAsJsonArray("nodes")){var root=raw.getAsJsonObject();if(entryId.equals(text(root,"id")))selected.addProperty("kind",text(root,"kind"));}
        for(int i=0;i<target.size();i++)if(boardId.equals(text(target.get(i).getAsJsonObject(),"id"))){
            selected.addProperty("id",identity);
            if(!identity.equals(boardId)){selected.remove("ownerId");selected.remove("inheritBoardId");selected.remove("sourceBoardId");selected.add("values",new JsonObject());}
            if(parts.size()>1)for(var raw:selected.getAsJsonArray("nodes")){var root=raw.getAsJsonObject();if(entryId.equals(text(root,"id"))){selected.addProperty("name",text(board,"name")+" · "+text(root,"name"));break;}}
            target.set(i,selected);break;
        }
        return new Selection(copy,identity,entryId);
    }
    static JsonArray boards(JsonObject state){return state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");}
    private static String text(JsonObject value,String key){return value.has(key)&&!value.get(key).isJsonNull()?value.get(key).getAsString():"";}
    private ExternalBoardComponents(){}
}

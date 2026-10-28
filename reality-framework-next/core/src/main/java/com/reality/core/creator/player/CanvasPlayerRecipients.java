package com.reality.core.creator.player;

import java.util.*;

/** The recipient of one output card; never changes the actor used by its checks or trigger. */
public record CanvasPlayerRecipients(String mode,List<String> players,List<String> excluded) {
    public CanvasPlayerRecipients {
        if(!Set.of("event","named","all").contains(mode))throw new IllegalArgumentException("未知效果玩家选择方式");
        players=normalize(players);excluded=normalize(excluded);
        if(mode.equals("named")&&players.isEmpty())throw new IllegalArgumentException("请填写至少一名效果接收玩家");
        if(!mode.equals("named")&&!players.isEmpty())throw new IllegalArgumentException("指定玩家名单只用于指定玩家模式");
    }
    private static List<String> normalize(List<String> list){
        if(list==null||list.size()>128)throw new IllegalArgumentException("玩家名单须为数组，最多 128 项");
        var normalized=new LinkedHashMap<String,String>();
        for(String raw:list){if(raw==null||raw.isBlank())throw new IllegalArgumentException("玩家名单不能含空白项");String id=PlayerIdentity.normalize(raw.trim());normalized.putIfAbsent(id.toLowerCase(Locale.ROOT),id);}
        return List.copyOf(normalized.values());
    }
    public boolean accepts(UUID id,String name){
        return excluded.stream().noneMatch(value->PlayerIdentity.matches(value,id,name))
                &&(!mode.equals("named")||players.stream().anyMatch(value->PlayerIdentity.matches(value,id,name)));
    }
    public boolean unchanged(){return mode.equals("event")&&excluded.isEmpty();}
}

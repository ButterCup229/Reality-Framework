package com.reality.neoforge.compat.voice;

import com.reality.common.creator.media.VoiceControlState.Policy;
import com.reality.common.creator.media.VoiceControlState;
import de.maxhenkel.voicechat.api.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Uses only plugin-owned hidden groups, never bypasses another group's password. */
final class VoiceGroups implements VoiceControlRuntime.Adapter {
    private record Selection(UUID before,UUID applied,VoiceControlState.Group policy) {}
    private final VoicechatServerApi api;
    private final Map<UUID,Selection> selections=new HashMap<>();
    private volatile Set<UUID> locked=Set.of();
    private final ThreadLocal<Boolean> changing=ThreadLocal.withInitial(()->false);
    VoiceGroups(VoicechatServerApi api) { this.api=api; }
    boolean internalChange() { return changing.get(); }
    boolean locked(UUID id){return locked.contains(id);}
    @Override public void groups(Map<UUID,Policy> policies,Set<UUID> online) {
        for(var id:List.copyOf(selections.keySet())) {
            if(!online.contains(id)||policies.getOrDefault(id,Policy.DEFAULT).group()==null) {
                var previous=selections.remove(id);var connection=api.getConnectionOf(id);
                if(connection!=null&&Objects.equals(id(connection.getGroup()),previous.applied)) set(connection,findGroup(previous.before));
            }
        }
        for(var entry:policies.entrySet()) {
            var id=entry.getKey();var desired=entry.getValue().group();
            if(desired==null||!online.contains(id))continue;
            var connection=api.getConnectionOf(id);if(connection==null||!connection.isConnected())continue;
            var previous=selections.get(id);var current=id(connection.getGroup());
            if(previous!=null&&previous.policy.equals(desired)&&(!desired.locked()||Objects.equals(previous.applied,current)))continue;
            Group group=null;
            if(desired.mode().equals("join")) {
                var groupId=UUID.nameUUIDFromBytes(("reality:voice:"+desired.type()+":"+desired.name()).getBytes(StandardCharsets.UTF_8));
                group=findGroup(groupId);
                if(group==null)group=api.groupBuilder().setId(groupId).setName("Reality · "+desired.name()).setHidden(true).setPersistent(false).setType(switch(desired.type()){case "OPEN" -> Group.Type.OPEN;case "ISOLATED" -> Group.Type.ISOLATED;default -> Group.Type.NORMAL;}).build();
                if(group==null)throw new IllegalStateException("无法创建规则语音组");
            }
            set(connection,group);
            // Connections are snapshots in the official API; setGroup does not update this instance.
            var updated=api.getConnectionOf(id);
            if(updated==null||!Objects.equals(id(updated.getGroup()),id(group)))continue; // Respect other plugins' cancellation.
            selections.put(id,new Selection(previous==null?current:previous.before,id(group),desired));
        }
        var locks=new HashSet<UUID>();
        selections.forEach((id,selection)->{var wanted=policies.getOrDefault(id,Policy.DEFAULT).group();if(wanted!=null&&wanted.locked()&&wanted.equals(selection.policy))locks.add(id);});
        locked=Set.copyOf(locks);
    }
    private void set(VoicechatConnection connection,Group group) {
        changing.set(true);try{connection.setGroup(group);}finally{changing.remove();}
    }
    private Group findGroup(UUID id) {
        if(id==null)return null;
        // 2.6.22 getGroup(missingId) returns an invalid wrapper rather than null.
        // Enumerating registered groups avoids passing that wrapper back into setGroup.
        return api.getGroups().stream().filter(group->id.equals(group.getId())).findFirst().orElse(null);
    }
    private static UUID id(Group group) { return group==null?null:group.getId(); }
}

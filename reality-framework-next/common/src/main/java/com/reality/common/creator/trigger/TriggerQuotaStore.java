package com.reality.common.creator.trigger;

import com.google.gson.Gson;
import com.reality.core.creator.trigger.CanvasTriggerQuota;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** World-private counts. Lazy session/login resets also work for offline players.
 * Mutations are coalesced by the adapter; reads never touch disk. */
public final class TriggerQuotaStore {
    private record Row(UUID id,UUID player,int remaining,UUID session,UUID login){}
    private record FileData(int format,List<Row> rows){}
    private final Path file;private final Map<String,Row> rows=new HashMap<>();
    private final Map<UUID,UUID> logins=new HashMap<>();private final UUID session=UUID.randomUUID();
    private UUID sharedLogin=UUID.randomUUID();private boolean dirty;
    private static final Gson JSON=new Gson();
    public TriggerQuotaStore(Path data)throws IOException{
        Files.createDirectories(data);file=data.resolve("creator-trigger-quotas.json");
        if(Files.isSymbolicLink(file))throw new IOException("触发次数文件不能是符号链接");
        if(Files.exists(file)){
            if(Files.size(file)>16*1024*1024)throw new IOException("触发次数文件超出容量，原记录保留");
            var saved=JSON.fromJson(Files.readString(file),FileData.class);
            if(saved==null||saved.format()!=1||saved.rows()==null||saved.rows().size()>65536)throw new IOException("触发次数文件无效，原记录保留");
            for(var r:saved.rows())if(r==null||r.id()==null||r.session()==null||r.remaining()<0||rows.putIfAbsent(key(r.id(),r.player()),r)!=null)throw new IOException("触发次数记录无效，原记录保留");
        }
    }
    private static String key(UUID id,UUID player){return id+":"+(player==null?"shared":player);}
    public void login(UUID player){logins.put(player,UUID.randomUUID());sharedLogin=UUID.randomUUID();}
    public TriggerQuotaTarget.Account account(CanvasTriggerQuota q,UUID player){
        if(q.scope().equals("player")&&player==null)throw new IllegalArgumentException("个人触发次数缺少实际玩家");
        UUID who=q.scope().equals("shared")?null:player;String key=key(q.id(),who);
        return new TriggerQuotaTarget.Account(){
            public String identity(){return key;}
            public int remaining(){var r=rows.get(key);UUID login=who==null?sharedLogin:logins.get(who);
                if(r==null||Set.of("server","session").contains(q.reset())&&!session.equals(r.session())
                        ||Set.of("login","session").contains(q.reset())&&login!=null&&!login.equals(r.login()))return q.initial();
                return Math.max(q.minimum(),Math.min(q.capacity(),r.remaining()));
            }
            public TriggerQuotaTarget.QuotaChange plan(boolean consume,int restore,boolean full){
                if(restore<0)throw new IllegalArgumentException("恢复次数不能为负数");
                var before=rows.get(key);int value=remaining();if(consume&&value<=q.minimum())throw new IllegalStateException("本触发卡的次数已达下限");
                long after=full?q.capacity():(long)value-(consume?1:0)+restore;
                var next=new Row(q.id(),who,(int)Math.min(q.capacity(),Math.max(q.minimum(),after)),session,who==null?sharedLogin:logins.get(who));
                if(before==null&&rows.size()>=65536)throw new IllegalStateException("触发次数记录已达容量");
                return new TriggerQuotaTarget.QuotaChange(){
                    private boolean applied;
                    public String identity(){return key;}
                    public int before(){return value;}
                    public int after(){return next.remaining();}
                    public void apply(){if(applied||!Objects.equals(rows.get(key),before))throw new IllegalStateException("触发次数已变化，未重复结算");rows.put(key,next);applied=true;dirty=true;}
                    public void restore(){if(!applied)return;if(before==null)rows.remove(key);else rows.put(key,before);applied=false;dirty=true;}
                };
            }
        };
    }
    public void flush()throws IOException{
        if(!dirty)return;var temp=Files.createTempFile(file.getParent(),"trigger-quotas-",".tmp");
        try{Files.writeString(temp,JSON.toJson(new FileData(1,rows.values().stream().sorted(Comparator.comparing(r->key(r.id(),r.player()))).toList())));
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);dirty=false;
        }finally{Files.deleteIfExists(temp);}
    }
}

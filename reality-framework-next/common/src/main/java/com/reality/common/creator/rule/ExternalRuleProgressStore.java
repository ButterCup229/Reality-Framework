package com.reality.common.creator.rule;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventCombination;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.event.EventType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** World-private, per-player progress. Only accepted inputs that accumulate/wait write.
 * EXECUTING is deliberately not replayed after a crash: Minecraft saves are not one transaction
 * with this file. Publishing a new rule generation explicitly starts a fresh accumulator. */
public final class ExternalRuleProgressStore {
    /** First failure only; adapters must log it in full, without ordinary warning throttling. */
    public static final class UncertainClockException extends IllegalStateException{
        private UncertainClockException(String message,RuntimeException cause){super(message,cause);}
    }
    public static final class UncertainFlowException extends IllegalStateException implements CanvasChangeQueue.UncertainCommit{
        private UncertainFlowException(String message,Throwable cause){super(message,cause);}
    }
    public record Wait(long due,int priority,Boolean rangeInside,Integer stage){
        public Wait(long due,int priority,Boolean rangeInside){this(due,priority,rangeInside,null);}
        public Wait(long due,int priority){this(due,priority,null);}
        public Wait{if(due<0||priority==Integer.MIN_VALUE||stage!=null&&(stage<0||stage>30))throw new IllegalArgumentException("规则等待时间或优先级无效");}
    }
    public record Entry(UUID rule,long generation,CanvasEventCombination.State state,String status,Wait pending,UUID route){
        public Entry(UUID rule,long generation,CanvasEventCombination.State state,String status,Wait pending){this(rule,generation,state,status,pending,null);}
        public Entry(UUID rule,long generation,CanvasEventCombination.State state,String status){this(rule,generation,state,status,null);}
        public Entry{Objects.requireNonNull(rule);Objects.requireNonNull(state);
            if(generation<0||!Set.of("READY","WAITING","EXECUTING").contains(status)||state.mask()<0||state.mask()>0xffff_ffffL
                    ||state.cursor()<0||state.cursor()>31||state.time()<0||state.started()!=null&&(state.started()<0||state.started()>state.time())
                    ||state.lastToken()!=null&&state.lastToken().length()>512
                    ||status.equals("READY")&&pending!=null||status.equals("WAITING")&&pending==null||pending!=null&&pending.due()<state.time()
                    ||route!=null&&(pending!=null&&pending.stage()!=null&&(!Objects.equals(state.readyAt(),pending.due())||state.cursor()!=pending.stage()+1)
                    ||state.readyAt()!=null&&(pending==null||pending.stage()==null)))throw new IllegalArgumentException("规则进度无效");}
    }
    public record Catalog(int format,UUID player,List<Entry> entries){
        public Catalog{Objects.requireNonNull(player);entries=List.copyOf(entries);if(format<1||format>5||entries.size()>(format<4?256:4096))throw new IllegalArgumentException("规则进度版本或容量无效");
            var ids=new HashSet<String>();for(var e:entries)if(!ids.add(e.rule()+":"+e.route())||format<3&&e.pending()!=null&&e.pending().rangeInside()!=null||format<4&&(e.route()!=null||e.state().readyAt()!=null||e.pending()!=null&&e.pending().stage()!=null)||format<5&&e.state().origins()!=null)throw new IllegalArgumentException("重复规则进度或版本不支持逐卡来源");}
    }
    private final Path data,root;
    private final Map<UUID,Catalog> cache=new LinkedHashMap<>(16,.75f,true);
    private record ClockKey(UUID player,UUID rule,long generation){}
    private final Map<ClockKey,Long> immediateClocks=new HashMap<>();
    private final Set<ClockKey> inFlight=new HashSet<>();
    // Fail closed for this rule even if saving an uncertain effect marker fails. Unlike the
    // LRU/player cache, these guards survive logout and unrelated rule publications.
    private final Map<UUID,Long> blockedClocks=new HashMap<>();
    public ExternalRuleProgressStore(Path data){this.data=data.toAbsolutePath().normalize();root=this.data.resolve("rule-progress");}
    public Catalog read(UUID player)throws IOException{
        var cached=cache.get(player);if(cached!=null)return cached;
        var file=file(player);Catalog loaded;
        if(!Files.exists(file))loaded=new Catalog(2,player,List.of());
        else{if(Files.size(file)>512_000)throw new IOException("玩家规则进度过大，原文件保留");try{
            loaded=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Catalog.class));if(!player.equals(loaded.player()))throw new IllegalArgumentException("进度玩家身份不一致");
        }catch(RuntimeException error){throw new IOException("玩家规则进度损坏，原文件保留",error);}}
        cache.put(player,loaded);trim();return loaded;
    }
    public boolean accept(ExternalRule rule,UUID player,EventType event,long now,String token,Runnable complete)throws IOException{
        return accept(rule,player,event,now,token,-1,complete);
    }
    public Entry entry(ExternalRule rule,UUID player)throws IOException{
        return read(player).entries().stream().filter(e->e.route()==null&&e.rule().equals(rule.id())&&e.generation()==rule.generation()).findFirst().orElse(null);
    }
    public boolean accept(ExternalRule rule,UUID player,EventType event,long now,String token,int priority,Runnable complete)throws IOException{
        return accept(rule,player,event,now,token,priority,null,complete);
    }
    public boolean accept(ExternalRule rule,UUID player,EventType event,long now,String token,int priority,Boolean rangeInside,Runnable complete)throws IOException{
        Objects.requireNonNull(rule.combination());if(!rule.enabled())return false;
        var clockKey=new ClockKey(player,rule.id(),rule.generation());
        if(Objects.equals(blockedClocks.get(rule.id()),rule.generation()))throw new IllegalStateException("周期规则结算不确定，已停止本代规则；请核对日志后重新发布");
        if(inFlight.contains(clockKey))return false;
        var before=read(player);var old=entry(rule,player);
        if(old!=null&&old.status().equals("WAITING"))return false; // one wait per player/rule; no next-round accumulation
        if(old!=null&&!old.status().equals("READY"))throw new IllegalStateException("该玩家的规则效果结算状态不确定；未自动重放，请核对后重新发布规则");
        var step=rule.combination().step(event,now,token,old==null?null:old.state());
        if(old!=null&&old.state().equals(step.next()))return false;
        // Unrelated events do not create empty files or consume storage.
        if(!rule.combination().events().contains(event))return false;
        var ready=new Entry(rule.id(),rule.generation(),step.next(),"READY");
        if(!step.fire()){
            if(old!=null&&old.state().mask()==step.next().mask()&&old.state().cursor()==step.next().cursor()&&Objects.equals(old.state().started(),step.next().started())){
                // Repeating an already collected event only updates the transient dedup/time
                // sample. It must not rewrite a whole player file on every attack/tick.
                var entries=new ArrayList<>(before.entries());entries.removeIf(e->e.rule().equals(rule.id()));entries.add(ready);cache.put(player,new Catalog(before.format(),player,entries));
            }else put(before,ready);
            return false;
        }
        if(rule.mounts()!=null&&rule.mounts().delayed()){
            // Progress and its wait are ONE durable update, not two loosely coordinated files.
            if(rule.mounts().range()!=null&&rule.mounts().range().mode().equals("events")&&rule.mounts().timer().exit().equals("cancel")&&rangeInside==null)throw new IllegalArgumentException("范围组合等待缺少接收时位置");
            put(before,new Entry(rule.id(),rule.generation(),step.next(),"WAITING",new Wait(Math.addExact(now,rule.mounts().timer().duration()),priority,rangeInside)));
            return true;
        }
        if(event==EventType.INTERVAL&&(!rule.combination().persistent()||rule.combination().events().size()==1))
            return instantClock(rule,player,clockKey,ready,now,complete);
        var executing=put(before,new Entry(rule.id(),rule.generation(),step.next(),"EXECUTING"));
        try{complete.run();}
        catch(RuntimeException failure){
            // CanvasEffectEngine rolls back ordinary failures; suppressed errors mean rollback
            // itself was uncertain and the durable EXECUTING marker must remain.
            if(failure.getSuppressed().length==0)try{write(executing,before);}catch(IOException rollback){failure.addSuppressed(rollback);}
            throw failure;
        }
        put(executing,ready);return true;
    }
    /** A stateless clock pulse has nothing to resume. Like a standalone immediate tick rule,
     * success does not prewrite a crash marker; actual actions and accumulating/delayed rules
     * keep the durable path above. A caught uncertain failure still gets a durable stop marker. */
    private boolean instantClock(ExternalRule rule,UUID player,ClockKey key,Entry ready,long now,Runnable complete)throws IOException{
        if(Objects.equals(immediateClocks.get(key),now))return false;
        immediateClocks.put(key,now);inFlight.add(key);
        try{complete.run();}
        catch(RuntimeException failure){
            if(failure.getSuppressed().length>0){
                blockedClocks.put(rule.id(),rule.generation());
                try{
                    // Other rules may have committed during a native callback: merge into
                    // the CURRENT catalog, never overwrite it with our before-snapshot.
                    put(read(player),new Entry(rule.id(),rule.generation(),ready.state(),"EXECUTING"));
                }catch(IOException|RuntimeException save){
                    failure.addSuppressed(save);
                    throw new UncertainClockException("周期效果结算不确定，且封锁标记保存失败；本会话已停止该规则，重启前必须修正或停用规则",failure);
                }
                throw new UncertainClockException("周期效果结算不确定；已保存该玩家的封锁标记，并停止本会话的同代规则，请核对日志后重新发布",failure);
            }
            throw failure;
        }finally{inFlight.remove(key);}
        return true;
    }
    /** Clock dedup is session-local; only rule replacement/unpublishing releases fail-closed guards. */
    public void retainRules(Map<UUID,ExternalRule> rules){
        immediateClocks.keySet().removeIf(k->{var r=rules.get(k.rule());return r==null||!r.enabled()||r.generation()!=k.generation();});
        blockedClocks.entrySet().removeIf(e->{var r=rules.get(e.getKey());return r==null||!r.enabled()||r.generation()!=e.getValue();});
    }
    public void forgetPlayer(UUID player){immediateClocks.keySet().removeIf(k->k.player().equals(player));}
    public List<Entry> flowEntries(ExternalRule rule,UUID player)throws IOException{
        if(rule.flow()==null)throw new IllegalArgumentException("缺少多入口流程");
        if(Objects.equals(blockedClocks.get(rule.id()),rule.generation()))throw new IllegalStateException("本代规则结算不确定，已停止自动重放");
        return read(player).entries().stream().filter(e->e.route()!=null&&e.rule().equals(rule.id())&&e.generation()==rule.generation()).toList();
    }
    public record FlowChange(UUID player,List<Entry> before,List<Entry> after){public FlowChange{Objects.requireNonNull(player);before=List.copyOf(before);after=List.copyOf(after);}}
    /** All paths from this input share one commit. Never undo costs from older inputs.
     * Markers cover the effects/file boundary; caught rollback uncertainty fails closed. */
    public void commitFlows(ExternalRule rule,List<FlowChange> changes,Runnable effects,boolean sideEffects)throws IOException{
        if(rule.flow()==null||!rule.enabled())throw new IllegalArgumentException("多入口规则未启用");
        if(Objects.equals(blockedClocks.get(rule.id()),rule.generation()))throw new IllegalStateException("规则结算不确定，未重放");
        var keys=changes.stream().map(c->new ClockKey(c.player(),rule.id(),rule.generation())).toList();
        if(keys.stream().anyMatch(inFlight::contains))throw new IllegalStateException("同一次全局规则正在结算");
        var routeIds=new HashSet<UUID>();rule.flow().programs().forEach(p->routeIds.add(p.id()));
        for(var c:changes)for(var e:c.after())if(!e.rule().equals(rule.id())||e.generation()!=rule.generation()||e.route()==null||!routeIds.contains(e.route()))throw new IllegalArgumentException("进度不属于当前全局流程");
        inFlight.addAll(keys);var marked=new ArrayList<FlowChange>();boolean applied=false;
        try{
            for(var c:changes){
                var next=sideEffects?c.after().stream().map(e->new Entry(e.rule(),e.generation(),e.state(),"EXECUTING",e.pending(),e.route())).toList():c.after();
                replaceFlows(rule,c.player(),c.before(),next);marked.add(new FlowChange(c.player(),c.before(),next));
            }
            effects.run();applied=true;
            if(sideEffects)for(int i=0;i<changes.size();i++){var c=changes.get(i);replaceFlows(rule,c.player(),marked.get(i).after(),c.after());}
        }catch(IOException|RuntimeException failure){
            if(!applied&&failure.getSuppressed().length==0){
                for(int i=marked.size()-1;i>=0;i--)try{var c=marked.get(i);replaceFlows(rule,c.player(),c.after(),c.before());}catch(IOException|RuntimeException rollback){failure.addSuppressed(rollback);}
            }
            if(applied||failure.getSuppressed().length>0){blockedClocks.put(rule.id(),rule.generation());throw new UncertainFlowException("多入口规则结算不确定；原执行标记保留，禁止自动重放，请核对日志",failure);}
            throw failure;
        }finally{inFlight.removeAll(keys);}
    }
    private void replaceFlows(ExternalRule rule,UUID player,List<Entry> expected,List<Entry> next)throws IOException{
        var before=read(player);var current=before.entries().stream().filter(e->e.route()!=null&&e.rule().equals(rule.id())&&e.generation()==rule.generation()).toList();
        if(!new HashSet<>(current).equals(new HashSet<>(expected)))throw new IllegalStateException("全局流程进度已变化");
        var entries=new ArrayList<>(before.entries());entries.removeIf(e->e.rule().equals(rule.id()));entries.addAll(next);
        write(before,new Catalog(Math.max(before.format(),entries.stream().anyMatch(e->e.state().origins()!=null)?5:4),player,entries));
    }
    public boolean finish(ExternalRule rule,UUID player,Entry expected,Runnable complete)throws IOException{
        var before=read(player);var old=entry(rule,player);
        if(!rule.enabled()||old==null||!old.equals(expected)||!old.status().equals("WAITING"))return false;
        var executing=put(before,new Entry(old.rule(),old.generation(),old.state(),"EXECUTING",old.pending()));
        try{complete.run();}catch(RuntimeException failure){
            if(failure.getSuppressed().length==0)try{write(executing,before);}catch(IOException rollback){failure.addSuppressed(rollback);}
            throw failure;
        }
        put(executing,new Entry(old.rule(),old.generation(),old.state(),"READY"));return true;
    }
    public void cancel(ExternalRule rule,UUID player,Entry expected)throws IOException{
        var before=read(player);var old=entry(rule,player);
        if(old!=null&&old.equals(expected)&&old.status().equals("WAITING"))put(before,new Entry(old.rule(),old.generation(),old.state(),"READY"));
    }
    private Catalog put(Catalog before,Entry entry)throws IOException{
        var entries=new ArrayList<>(before.entries());entries.removeIf(e->e.rule().equals(entry.rule()));entries.add(entry);var next=new Catalog(Math.max(before.format(),entries.stream().anyMatch(e->e.pending()!=null&&e.pending().rangeInside()!=null)?3:2),before.player(),entries);write(before,next);return next;
    }
    private void write(Catalog before,Catalog next)throws IOException{
        if(cache.get(before.player())!=before)throw new IllegalStateException("规则进度已变化");if(before.equals(next))return;
        var file=file(before.player());String json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next);if(json.getBytes(StandardCharsets.UTF_8).length>512_000)throw new IOException("玩家规则进度超过容量");
        Files.createDirectories(root);
        if(before.format()<next.format()&&Files.exists(file)){
            var backup=Files.createTempFile(root,before.player()+"-v"+before.format()+"-",".backup");Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);
        }
        var temporary=Files.createTempFile(root,"rule-progress-",".tmp");
        try{Files.writeString(temporary,json,StandardCharsets.UTF_8);try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException unsupported){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}cache.put(before.player(),next);trim();}finally{Files.deleteIfExists(temporary);}
    }
    private Path file(UUID player)throws IOException{
        var file=root.resolve(player+".json");new DefaultRealityPathService().validatePathSafety(file,data,null);
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)))throw new IOException("规则进度路径不是普通文件，保留原件");return file;
    }
    private void trim(){while(cache.size()>256)cache.remove(cache.keySet().iterator().next());}
}

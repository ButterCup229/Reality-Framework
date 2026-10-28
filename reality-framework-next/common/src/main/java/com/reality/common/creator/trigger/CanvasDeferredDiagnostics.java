package com.reality.common.creator.trigger;

import java.util.*;
import java.util.function.Function;

/** Bounded, read-only projection. No locating inventories, advancing clocks or retrying effects. */
public final class CanvasDeferredDiagnostics {
    public static final int LIMIT=200;
    public record Row(UUID id,String source,UUID blueprint,UUID program,UUID instance,UUID actor,UUID target,
                      UUID participant,String participantState,String dimension,String created,String due,String remainingTicks,
                      String status,boolean destroyed,String reason){}
    public record Snapshot(boolean available,String tick,int total,int pending,int failed,int uncertain,int omitted,List<Row> rows){
        public Snapshot{rows=List.copyOf(rows);}
    }
    public static Snapshot project(boolean available,long now,List<CanvasDeferredStore.Task> tasks,Function<CanvasDeferredStore.Task,String> pendingReason){
        if(now<0)throw new IllegalArgumentException("诊断时钟无效");
        if(!available)return new Snapshot(false,Long.toString(now),0,0,0,0,0,List.of());
        int pending=0,failed=0,uncertain=0;
        for(var task:tasks)switch(task.status()){case "PENDING","READY","CANCELLED"->pending++;case "FAILED"->failed++;case "EXECUTING"->uncertain++;default->throw new IllegalArgumentException("未知等待状态");}
        var frozen=new HashSet<CanvasDeferredStore.Group>();for(var t:tasks)if(t.status().equals("EXECUTING"))frozen.add(t.group());
        var rows=tasks.stream().sorted(Comparator.comparingInt(CanvasDeferredDiagnostics::rank).thenComparingLong(CanvasDeferredStore.Task::due).thenComparing(t->t.id().toString())).limit(LIMIT).map(t->{
            String reason=switch(t.status()){
                case "EXECUTING"->"执行结果未确认，保持冻结；不要手动重放或退款，先核对已发生的输出与服务端日志。";
                case "FAILED"->t.error().isBlank()?"执行失败，原记录保留；请检查配置与服务端日志。":t.error();
                case "READY"->"中间等待已经结束，仍需下一次真实事件并检查当时条件；不会自动给效果。";
                case "CANCELLED"->"中间等待已取消；下次输入会清除旧步骤，不会恢复旧资格。";
                default->frozen.contains(t.group())?"同一事件含执行结果不确定的分支，本组保持冻结；不要重放或退款。":!t.error().isBlank()?"上次记录："+t.error():now<t.due()?"等待到期；此面板不会推进时间或执行效果。":Objects.toString(pendingReason.apply(t),"已到期，等待运行器核验依赖；只读快照不保证本 tick 已结算。");
            };
            if(reason.length()>1200)reason=reason.substring(0,1200);
            var participant=t.waitingParticipant();
            return new Row(t.id(),t.potionSource()!=null?(t.potionSource().player()?"potion_player":"potion_entity"):t.physicalItem()?"item":t.blockSource()!=null?"block":"entity",t.blueprint(),t.program(),t.item(),t.actor(),t.target(),t.potionSource()!=null?t.actor():participant==null?null:participant.player(),
                    t.potionSource()!=null?"potion_actor":t.physicalItem()?"item_owner":participant==null?"legacy_unknown":participant.player()==null?"none":"player",t.dimension(),Long.toString(t.created()),Long.toString(t.due()),Long.toString(Math.max(0,t.due()-now)),t.status(),t.destroyed(),reason);
        }).toList();
        return new Snapshot(true,Long.toString(now),tasks.size(),pending,failed,uncertain,tasks.size()-rows.size(),rows);
    }
    private static int rank(CanvasDeferredStore.Task t){return switch(t.status()){case "EXECUTING"->0;case "FAILED"->1;default->2;};}
    private CanvasDeferredDiagnostics(){}
}

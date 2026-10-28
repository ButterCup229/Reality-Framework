package com.reality.core.creator.trigger;

import java.util.Set;

/** Pure range/timer state machine shared by all server-side authored triggers. */
public record CanvasTriggerMounts(Range range, Timer timer, Window window) {
    public CanvasTriggerMounts(Range range,Timer timer){this(range,timer,null);}
    /** Independent input gate; disabled author settings remain editable without executing. */
    public record Window(boolean enabled,int startTick,int endTick){
        public Window{new CanvasTimeWindow(startTick,endTick);}
        public CanvasTimeWindow value(){return new CanvasTimeWindow(startTick,endTick);}
    }
    public record Range(boolean enabled, String mode, CanvasRegion region) {
        public Range {
            if (!Set.of("inside", "enter", "leave", "events").contains(mode) || region == null)
                throw new IllegalArgumentException("范围挂载无效");
        }
    }
    public record Timer(boolean enabled, String mode, String unit, long ticks, String exit, Integer windowStart, Integer windowEnd) {
        public Timer(boolean enabled,String mode,String unit,long ticks,String exit){this(enabled,mode,unit,ticks,exit,null,null);}
        public Timer {
            if (!Set.of("interval", "delay", "window").contains(mode) || !Set.of("tick", "second", "day").contains(unit)
                    || !Set.of("cancel", "continue").contains(exit) || ticks < 1)
                throw new IllegalArgumentException("定时挂载无效");
            if (Math.multiplyExact(ticks, multiplier(unit)) > 9_007_199_254_740_991L)
                throw new IllegalArgumentException("定时时长超出可表示范围");
            if(mode.equals("window")){
                if(windowStart==null||windowEnd==null)throw new IllegalArgumentException("时间窗需要开始与结束时刻");
                new CanvasTimeWindow(windowStart,windowEnd);
            }else if(windowStart!=null||windowEnd!=null)throw new IllegalArgumentException("非时间窗挂载不能附带窗口参数");
        }
        private static long multiplier(String unit) { return switch(unit) {case "second" -> 20; case "day" -> 24000; default -> 1;}; }
        public long duration() { return Math.multiplyExact(ticks, multiplier(unit)); }
        public CanvasTimeWindow window(){return mode.equals("window")?new CanvasTimeWindow(windowStart,windowEnd):null;}
        @Override public String toString(){return "Timer[enabled="+enabled+", mode="+mode+", unit="+unit+", ticks="+ticks+", exit="+exit+(mode.equals("window")?", windowStart="+windowStart+", windowEnd="+windowEnd:"")+"]";}
    }
    public record State(Boolean inside, Long due, Long last, long time) {
        public static State empty() { return new State(null, null, null, -1); }
    }
    public record Step(boolean fire, State next) {}
    public CanvasTriggerMounts {
        if(window!=null&&window.enabled()&&timer!=null&&timer.enabled()&&timer.mode().equals("window"))
            throw new IllegalArgumentException("不能同时启用旧定时窗口与独立时间窗，请只保留一个入口条件");
        if (range != null && range.enabled() && !range.mode().equals("inside")
                && timer != null && timer.enabled() && timer.mode().equals("interval"))
            throw new IllegalArgumentException("进入 / 离开是单次事件，请选择延迟；周期检查使用范围内模式");
    }
    public boolean spatialTransition() { return range != null && range.enabled() && !range.mode().equals("inside"); }
    public boolean delayed() { return timer != null && timer.enabled() && timer.mode().equals("delay"); }
    public CanvasTimeWindow timeWindow(){return window!=null&&window.enabled()?window.value():timer!=null&&timer.enabled()?timer.window():null;}
    public boolean acceptsTime(long worldDayTime){var active=timeWindow();return active==null||active.contains(worldDayTime);}
    /** Old durable wait/combination signatures include this exact representation. */
    @Override public String toString(){return "CanvasTriggerMounts[range="+range+", timer="+timer+(window==null?"":", window="+window)+"]";}
    /** A spatial transition is an event, never a replacement for a configured action. */
    public static void validateEvent(String event, CanvasTriggerMounts mounts) {
        validateEvent(event,mounts,false);
    }
    /** Only a caller that has validated a real periodic combination may open its tick input. */
    public static void validateEvent(String event, CanvasTriggerMounts mounts,boolean periodicCombination) {
        validateEvent(event,mounts,periodicCombination,false,false);
    }
    /** Rule envelopes own their clocks. This must not authorize physical-object tick inputs. */
    public static void validateGlobalEvent(String event,CanvasTriggerMounts mounts,CanvasEventCombination combination){
        if(combination!=null&&combination.events().stream().anyMatch(CanvasEventProgram::spatialEvent)){validateSpatialCombination(mounts);return;}
        validateEvent(event,mounts,combination!=null&&combination.events().contains(com.reality.core.event.EventType.INTERVAL),combination==null,true);
    }
    /** Direct physical triggers own a local clock; function outlets remain a separate compiler boundary. */
    public static void validateObjectEvent(String event,CanvasTriggerMounts mounts,boolean periodicCombination){
        validateEvent(event,mounts,periodicCombination,true,true);
    }
    /** A combination's range is an event source. It must not become an inside-only guard
     * for its unrelated actions or clock pulses. Directions are selected by its members. */
    public static void validateSpatialCombination(CanvasTriggerMounts mounts){
        if(mounts==null||mounts.range()==null||!mounts.range().enabled()||!mounts.range().mode().equals("events"))
            throw new IllegalArgumentException("范围组合需要启用事件范围，进入／离开方向由事件列表决定");
        if(mounts.timer()!=null&&mounts.timer().enabled()&&mounts.timer().mode().equals("interval"))
            throw new IllegalArgumentException("范围组合的周期请放在事件列表，定时挂载用于完成后延迟或每日时段");
    }
    private static void validateEvent(String event,CanvasTriggerMounts mounts,boolean periodicCombination,boolean directSingle,boolean globalDelay){
        boolean singlePeriodic=directSingle&&mounts!=null&&mounts.window()!=null&&mounts.window().enabled()
                &&(mounts.timer()==null||!mounts.timer().enabled()||mounts.timer().mode().equals("interval")||globalDelay&&mounts.delayed());
        boolean reactiveWindow=directSingle&&mounts!=null&&mounts.window()!=null&&mounts.window().enabled()
                &&(mounts.timer()==null||!mounts.timer().enabled()||event.equals("change")&&mounts.delayed());
        if(mounts!=null&&mounts.timeWindow()!=null&&(Set.of("change","sustain").contains(event)&&!reactiveWindow||event.equals("tick")&&!periodicCombination&&!singlePeriodic))
            throw new IllegalArgumentException("单周期时间窗需要直接对象触发或全局规则的独立每日时段；周期与等待分开设置；数值改变／持续检查只支持独立每日时段及范围内检查，不能另挂时钟；旧定时窗口请显式转换");
        boolean spatial = Set.of("enter_range", "leave_range").contains(event);
        if (spatial) {
            if (mounts == null || !mounts.spatialTransition()
                    || !mounts.range().mode().equals(event.equals("enter_range") ? "enter" : "leave"))
                throw new IllegalArgumentException("进入 / 离开范围事件需要匹配且启用的范围挂载");
        } else if (mounts != null && mounts.spatialTransition())
            throw new IllegalArgumentException("进入 / 离开范围是独立事件；吃完等动作上的范围只能检查是否在里面，请确认旧配置");
    }
    public Step step(boolean baseAccepted, Boolean inside, long now, State previous) {
        if(timeWindow()!=null)throw new IllegalArgumentException("时间窗需要实际世界日内时钟，不能使用经过 tick 代替");
        return step(baseAccepted,inside,now,0,previous);
    }
    /** Clock requirements gate this input only; outside-window observations still update range baselines. */
    public Step step(boolean baseAccepted,Boolean inside,long now,long worldDayTime,State previous){
        return step(baseAccepted,inside,now,worldDayTime,previous,false);
    }
    /** A single clock input has a cadence even without a timer attachment, unlike actual actions. */
    public Step stepPeriodic(boolean baseAccepted,Boolean inside,long now,long worldDayTime,long defaultInterval,State previous){
        if(defaultInterval<1||spatialTransition()||timer!=null&&timer.enabled()&&timer.mode().equals("window"))
            throw new IllegalArgumentException("单周期输入需要正整数间隔及范围内检查，旧定时窗口请显式转换");
        // A delay is not the source clock. Existing waits must still be sampled between pulses.
        long interval=timer!=null&&timer.enabled()&&timer.mode().equals("interval")?timer.duration():defaultInterval;
        return step(baseAccepted&&now>0&&now%interval==0,inside,now,worldDayTime,previous,true);
    }
    private Step step(boolean baseAccepted,Boolean inside,long now,long worldDayTime,State previous,boolean periodicInput){
        if (now < 0) throw new IllegalArgumentException("触发时间不能为负数");
        var before = previous == null || now < previous.time() ? State.empty() : previous;
        var r = range != null && range.enabled() ? range : null;
        var t = timer != null && timer.enabled() ? timer : null;
        String mode = r == null ? "inside" : r.mode();
        boolean changed = r != null && before.time() == now - 1 && inside != null && before.inside() != null && !inside.equals(before.inside());
        boolean source = switch(mode) {
            case "enter" -> baseAccepted && changed && Boolean.TRUE.equals(inside);
            case "leave" -> baseAccepted && changed && Boolean.FALSE.equals(inside);
            default -> baseAccepted && (r == null || Boolean.TRUE.equals(inside));
        };
        // Gate only a new input. An already accepted due task is evaluated below without
        // rechecking the window; range observations still advance their real baseline.
        source &= acceptsTime(worldDayTime);
        Long due = before.due();
        Boolean nextInside = r == null ? before.inside() : inside;
        if (r != null && inside == null) return new Step(false, new State(null, due, before.last(), now));
        boolean fire;
        if (t == null) fire = source;
        else if(t.mode().equals("window"))fire=source;
        else if (t.mode().equals("interval")) fire = source && now > 0 && now % t.duration() == 0;
        else {
            boolean allowedInside = !mode.equals("leave");
            if (due != null && r != null && inside != allowedInside && t.exit().equals("cancel")) due = null;
            if (source && due == null && !Long.valueOf(now).equals(before.last())) due = Math.addExact(now, t.duration());
            fire = due != null && now >= due && (r == null || inside == allowedInside || t.exit().equals("continue"));
            if (due != null && now >= due) due = null;
        }
        boolean statelessWindow=!periodicInput&&timeWindow()!=null&&(t==null||t.mode().equals("window"));
        if (!statelessWindow&&Long.valueOf(now).equals(before.last())) fire = false;
        return new Step(fire, new State(nextInside, due, fire&&!statelessWindow ? Long.valueOf(now) : before.last(), now));
    }
}

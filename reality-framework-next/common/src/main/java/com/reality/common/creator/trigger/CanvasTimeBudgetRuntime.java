package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudget;
import com.reality.core.event.EventType;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/** One physical source/trigger generation. The platform owns its private persistence location.
 * Action progress ALWAYS belongs to the actual participant, even if credits are shared.
 * A single input fans out to recipients as one credit expenditure, not one charge per target.
 * Preview/poll are pure reads. Only acceptance/settlement/checkpoint can call the save sink.
 */
public final class CanvasTimeBudgetRuntime {
    public static final int FORMAT = 3, LIMIT = 4096;
    public record Audience(UUID target, int priority) {}
    public record Counter(UUID player, CanvasTimeBudget.State state) {
        public Counter { Objects.requireNonNull(state); }
    }
    public record Progress(UUID participant, UUID target, CanvasEventCombination.State state) {
        public Progress { Objects.requireNonNull(state); }
    }
    public record Pending(UUID request, UUID participant, UUID actor, UUID target, int priority,
                          long created, boolean executing, Long due) {
        public Pending(UUID request,UUID participant,UUID actor,UUID target,int priority,long created,boolean executing){this(request,participant,actor,target,priority,created,executing,null);}
        public Pending {
            Objects.requireNonNull(request);
            if (created < 0 || created > CanvasTimeBudget.MAX_TICK) throw new IllegalArgumentException("计时等待的创建时刻无效");
            if(due!=null&&(due<=created||due>CanvasTimeBudget.MAX_TICK))throw new IllegalArgumentException("已扣储量的延迟必须晚于实际动作且在可表示时间内");
        }
        Pending mark(boolean value) { return new Pending(request, participant, actor, target, priority, created, value,due); }
    }
    /** Inert provenance from the obsolete click-first latch. Never fed back into execution. */
    public record Legacy(List<Progress> progress,List<Pending> pending) {
        public Legacy { progress=List.copyOf(progress);pending=List.copyOf(pending); }
    }
    public record Snapshot(int format, UUID source, String generation, long activation,
                           CanvasTimeBudget budget, CanvasEventCombination actions,
                           List<Counter> counters, List<Progress> progress, List<Pending> pending,Legacy legacy) {
        public Snapshot(int format,UUID source,String generation,long activation,CanvasTimeBudget budget,CanvasEventCombination actions,List<Counter> counters,List<Progress> progress,List<Pending> pending){this(format,source,generation,activation,budget,actions,counters,progress,pending,null);}
        public Snapshot {
            Objects.requireNonNull(source); Objects.requireNonNull(budget); Objects.requireNonNull(actions);
            if (format < 1 || format > FORMAT || generation == null || generation.isBlank() || generation.length() > 256
                    || activation < 0 || activation > CanvasTimeBudget.MAX_TICK)
                throw new IllegalArgumentException("计时数值进度版本或来源无效");
            counters = List.copyOf(counters); progress = List.copyOf(progress); pending = List.copyOf(pending);
            if (counters.size() > LIMIT || progress.size() > LIMIT || pending.size() > LIMIT)
                throw new IllegalArgumentException("计时数值进度超过安全容量，旧数据保留");
            var counterKeys = new HashSet<UUID>();
            for (var counter : counters) {
                if (!counterKeys.add(counter.player()) || (counter.player() == null) != budget.scope().equals("shared"))
                    throw new IllegalArgumentException("计时数值归属重复或与配置不符");
                budget.validate(counter.state());
                if (counter.state().time() < activation) throw new IllegalArgumentException("计时记录早于来源启用时刻");
            }
            var progressKeys = new HashSet<Person>();
            for (var row : progress) {
                participant(budget, row.participant());
                if (!progressKeys.add(new Person(row.participant(), row.target()))) throw new IllegalArgumentException("重复的计时动作进度");
                var state = row.state();
                if (state.time() < activation || state.time() > CanvasTimeBudget.MAX_TICK || state.mask() < 0
                        || state.mask() > ((1L << actions.events().size()) - 1) || state.cursor() < 0
                        || state.cursor() >= actions.events().size() || state.started() != null
                        && (state.started() < activation || state.started() > state.time())
                        || state.lastToken() == null || state.lastToken().isBlank() || state.lastToken().length() > 256)
                    throw new IllegalArgumentException("计时动作进度损坏");
            }
            var waitingKeys = new HashSet<Person>(); var cohorts = new HashMap<UUID,Pending>();
            for (var row : pending) {
                participant(budget, row.participant());
                if(row.due()!=null&&(format<3||!counterKeys.contains(budget.scope().equals("shared")?null:row.participant())))
                    throw new IllegalArgumentException("已扣储量的显式延迟需要新版记录及实际消费记录");
                if (row.created() < activation || !waitingKeys.add(new Person(row.participant(), row.target()))
                        || !progressKeys.contains(new Person(row.participant(), row.target())))
                    throw new IllegalArgumentException("计时等待必须属于唯一的已接受动作");
                var first = cohorts.putIfAbsent(row.request(), row);
                if (first != null && (!Objects.equals(first.participant(), row.participant())
                        || !Objects.equals(first.actor(), row.actor()) || first.created() != row.created()
                        || first.executing() != row.executing()||!Objects.equals(first.due(),row.due()))) throw new IllegalArgumentException("同次计时输出的参与者或结算状态不一致");
            }
            if(legacy!=null){
                if(format<2)throw new IllegalArgumentException("旧计时格式不能包含新版诊断记录");
                // Reuse all bounded role/cohort checks, without a recursive legacy payload.
                new Snapshot(1,source,generation,activation,budget,actions,List.of(),legacy.progress(),legacy.pending());
            }
        }
        private Snapshot contents(List<Counter> counters, List<Progress> progress, List<Pending> pending) {
            return new Snapshot(format, source, generation, activation, budget, actions, counters, progress, pending,legacy);
        }
    }
    private record Person(UUID participant, UUID target) {}
    public record Ticket(UUID request, UUID participant, UUID actor, List<Audience> audience, long now,Long due) {
        public Ticket(UUID request,UUID participant,UUID actor,List<Audience> audience,long now){this(request,participant,actor,audience,now,null);}
        public Ticket { Objects.requireNonNull(request); audience = List.copyOf(audience); }
    }
    private final Consumer<Snapshot> save;
    private Snapshot snapshot;
    private boolean saved, writing;
    private long nextCheck = Long.MIN_VALUE;
    private Map<UUID,CanvasTimeBudget.State> counterIndex;
    private Map<Person,Progress> progressIndex;
    private Map<UUID,List<Pending>> cohortIndex;
    private Set<UUID> busyCounters;
    private Set<UUID> occupiedCounters;
    private Set<UUID> waitingParticipants;
    private final Set<UUID> cancellations=new HashSet<>();
    private final Map<UUID,Long> retryAfter = new HashMap<>();
    private UUID settlingRequest;

    public CanvasTimeBudgetRuntime(UUID source, String generation, CanvasTimeBudget budget,
                                  CanvasEventCombination actions, long activation, Snapshot restored,
                                  Consumer<Snapshot> save) {
        this.save = Objects.requireNonNull(save);
        // Keep no-delay physical records at v2; v3 is installed only by an explicit paid delay.
        if (restored == null) snapshot = new Snapshot(2, source, generation, activation, budget, actions, List.of(), List.of(), List.of());
        else {
            if (!source.equals(restored.source()) || !generation.equals(restored.generation())
                    || !budget.equals(restored.budget()) || !actions.equals(restored.actions()))
                throw new IllegalArgumentException("计时进度不属于当前对象或触发配置；复制与新版本须使用新记录，不能借用旧进度");
            if(restored.format()==1){
                // Preserve balances/activation and uncertain executions. Old unfinished clicks
                // must not acquire the new meaning of an action performed with sufficient credit.
                var uncertain=restored.pending().stream().filter(Pending::executing).toList();
                var people=new HashSet<Person>();uncertain.forEach(p->people.add(new Person(p.participant(),p.target())));
                var progress=restored.progress().stream().filter(p->people.contains(new Person(p.participant(),p.target()))).toList();
                var legacy=restored.progress().isEmpty()&&restored.pending().isEmpty()?null:new Legacy(restored.progress(),restored.pending());
                snapshot=new Snapshot(2,source,generation,restored.activation(),budget,actions,restored.counters(),progress,uncertain,legacy);
            }else{snapshot = restored; saved = true;}
        }
        index();
    }

    public Snapshot snapshot() { return snapshot; }
    /** Lower bound for the adapter's next pending-work poll. MIN means a mutation requires
     * one fresh check; no pending cohorts always means MAX, even after an action/partial step.
     * Balance growth alone never needs a polling loop. */
    public long nextWake() { return cohortIndex.isEmpty()?Long.MAX_VALUE:nextCheck; }
    /** Call on actual activation, never from a visual or library read. One write, not per tick. */
    public void checkpoint() { install(snapshot); }

    public CanvasTimeBudget.State balance(UUID participant, long now) {
        participant(snapshot.budget(), participant);
        return snapshot.budget().advance(counter(participant), now);
    }

    /** A real immediate action needs no persistent click or background queue. Plan the debit
     * and its authored balance output as one CAS change, alongside the other effect writes. */
    public interface ImmediateDebit extends CanvasBudgetTarget {
        double balance();
        CanvasBudgetTarget.Change consumeOnly();
    }
    public ImmediateDebit immediateDebit(UUID participant,long now){
        return immediateDebit(participant,now,null,null,false);
    }
    public record ImmediateAction(ImmediateDebit debit,CanvasBudgetTarget.Change progress){}
    /** Explicit ALL/ORDERED progress is not a waiting click. Each accepted step must be
     * funded at that input; completion and consumption occur only on a fresh actual action. */
    public ImmediateAction immediateAction(UUID participant,EventType actual,long now,String token){
        return immediateActions(participant,List.of(actual),now,ignored->token);
    }
    /** Lifecycle inputs from one native operation share one balance and one final CAS.
     * They may advance distinct explicit steps, but cannot spend the same source twice. */
    public ImmediateAction immediateActions(UUID participant,List<EventType> actual,long now,java.util.function.Function<EventType,String> tokens){
        checkClock(now);participant(snapshot.budget(),participant);
        var events=actual.stream().distinct().filter(snapshot.actions().events()::contains).toList();
        if(events.isEmpty()||waitingParticipants.contains(participant)||occupiedCounters.contains(counterPlayer(participant))||busy(participant)||!snapshot.budget().ready(balance(participant,now)))return new ImmediateAction(null,null);
        if(!snapshot.actions().persistent())return new ImmediateAction(immediateDebit(participant,now),null);
        var person=new Person(participant,null);var before=progressIndex.get(person);
        if(before!=null&&now<before.state().time())throw new IllegalArgumentException("动作时钟倒退，原进度保留");
        var state=before==null?null:before.state();boolean fired=false;
        for(var event:events){
            var token=tokens.apply(event);if(token==null||token.isBlank()||token.length()>256)throw new IllegalArgumentException("物品组合需要当前实际动作身份");
            var step=snapshot.actions().step(event,now,token,state);state=step.next();if(step.fire()){fired=true;break;}
        }
        var after=new Progress(participant,null,state);
        if(after.equals(before))return new ImmediateAction(null,null);
        if(fired)return new ImmediateAction(immediateDebit(participant,now,before,after,true),null);
        return new ImmediateAction(null,immediateChange(participant,counterIndex.get(counterPlayer(participant)),null,false,before,after,true));
    }
    private ImmediateDebit immediateDebit(UUID participant,long now,Progress beforeProgress,Progress afterProgress,boolean progress){
        checkClock(now);participant(snapshot.budget(),participant);
        UUID key=counterPlayer(participant);if(waitingParticipants.contains(participant)||occupiedCounters.contains(key)||busy(participant))return null;
        var before=counterIndex.get(key);var debit=snapshot.budget().debit(counter(participant),now);
        if(!debit.accepted())return null;
        return new ImmediateDebit(){
            public String identity(){return snapshot.source()+":"+snapshot.generation()+":"+key;}
            public double balance(){return debit.next().balance().doubleValue();}
            public Change consumeOnly(){return change(debit.next());}
            public Change plan(String operation,double value){return change(snapshot.budget().change(debit.next(),operation,value,now));}
            private Change change(CanvasTimeBudget.State after){
                return immediateChange(participant,before,after,true,beforeProgress,afterProgress,progress);
            }
        };
    }
    private CanvasBudgetTarget.Change immediateChange(UUID participant,CanvasTimeBudget.State before,CanvasTimeBudget.State after,boolean counter,Progress beforeProgress,Progress afterProgress,boolean progress){
        UUID key=counterPlayer(participant);var person=new Person(participant,null);
        return new CanvasBudgetTarget.Change(){
            private boolean applied;
            public void apply(){
                if(applied||!Objects.equals(counterIndex.get(key),before)||progress&&!Objects.equals(progressIndex.get(person),beforeProgress)||occupiedCounters.contains(key)||busy(participant))throw new IllegalStateException("计时储量或动作在规划后已变化，未覆盖新值");
                install(snapshot.contents(counter?countersWith(key,after):snapshot.counters(),progress?progressWith(person,afterProgress):snapshot.progress(),snapshot.pending()));applied=true;
            }
            public void restore(){
                if(!applied)return;
                if(counter&&!Objects.equals(counterIndex.get(key),after)||progress&&!Objects.equals(progressIndex.get(person),afterProgress))throw new IllegalStateException("计时回滚遇到后续修改，原数据保留");
                install(snapshot.contents(counter?countersWith(key,before):snapshot.counters(),progress?progressWith(person,beforeProgress):snapshot.progress(),snapshot.pending()));applied=false;
            }
        };
    }
    private List<Progress> progressWith(Person person,Progress value){
        var rows=new ArrayList<>(snapshot.progress());rows.removeIf(p->new Person(p.participant(),p.target()).equals(person));if(value!=null)rows.add(value);return List.copyOf(rows);
    }

    /** A platform binds this endpoint to its current real object and explicit player role. */
    public CanvasBudgetTarget target(UUID participant, long now) {
        checkClock(now); participant(snapshot.budget(), participant);
        return new CanvasBudgetTarget() {
            public String identity() { return snapshot.source()+":"+snapshot.generation()+":"+counterPlayer(participant); }
            public Change plan(String operation, double value) {
                if (busy(participant) && !ownsSettlement(participant)) throw new IllegalStateException("这份计时数值正在结算，未重复修改");
                UUID key = counterPlayer(participant);
                var before = counterIndex.get(key);
                var after = snapshot.budget().change(before == null ? snapshot.budget().start(snapshot.activation()) : before, operation, value, now);
                return new Change() {
                    private boolean applied;
                    public void apply() {
                        if (applied || !Objects.equals(counterIndex.get(key), before)
                                || busy(participant) && !ownsSettlement(participant))
                            throw new IllegalStateException("计时数值在规划后已变化，未覆盖新值");
                        putCounter(key, after); applied = true;
                    }
                    public void restore() {
                        if (!applied) return;
                        if (!Objects.equals(counterIndex.get(key), after)) throw new IllegalStateException("计时回滚遇到后续修改，原数据保留");
                        putCounter(key, before); applied = false;
                    }
                };
            }
        };
    }

    /** Conditions BEFORE the trigger and its input time-window have already been checked.
     * Credit must already be sufficient at THIS input. Insufficient clicks are never recorded;
     * timer growth cannot manufacture/replay an action. One shared balance reserves one cohort.
     */
    public boolean accept(UUID participant, UUID actor, List<Audience> audience, EventType actual,
                          long now, String inputToken) {
        return accept(participant,actor,audience,actual,now,inputToken,null);
    }
    /** Explicit delay: atomically consume credit and save the funded continuation in this
     * source record. No second queue, deferred debit, future-credit gate or synthetic input. */
    public boolean acceptDelayed(UUID participant,UUID actor,List<Audience> audience,EventType actual,
                                 long now,String inputToken,long duration){
        if(duration<1||duration>CanvasTimeBudget.MAX_TICK-now)throw new IllegalArgumentException("储量延迟时长超出可表示范围");
        return accept(participant,actor,audience,actual,now,inputToken,now+duration);
    }
    private boolean accept(UUID participant,UUID actor,List<Audience> audience,EventType actual,
                           long now,String inputToken,Long due){
        checkClock(now); participant(snapshot.budget(), participant);
        if (inputToken == null || inputToken.isBlank() || inputToken.length() > 256)
            throw new IllegalArgumentException("计时动作需要稳定的真实事件标识");
        if (!snapshot.actions().events().contains(actual)) return false;
        if(busy(participant)||occupiedCounters.contains(counterPlayer(participant))||waitingParticipants.contains(participant)||!snapshot.budget().ready(balance(participant,now)))return false;
        audience = List.copyOf(audience); var unique = new HashSet<UUID>();
        for (var target : audience) if (!unique.add(target.target())) throw new IllegalArgumentException("同次计时输入的接收者重复");
        if (audience.size() > LIMIT) throw new IllegalArgumentException("计时输入接收者过多");
        var progress = new LinkedHashMap<Person,Progress>();
        for (var row : snapshot.progress()) progress.put(new Person(row.participant(), row.target()), row);
        var pending = new ArrayList<>(snapshot.pending()); var occupied = new HashSet<Person>();
        for (var row : pending) occupied.add(new Person(row.participant(), row.target()));
        UUID request = UUID.nameUUIDFromBytes((snapshot.source()+":"+snapshot.generation()+":"+participant+":"+inputToken).getBytes(StandardCharsets.UTF_8));
        boolean accepted = false;
        for (var target : audience) {
            var key = new Person(participant, target.target());
            if (occupied.contains(key)) continue;
            var previous = progress.get(key);
            if (previous != null && now < previous.state().time()) throw new IllegalArgumentException("动作时钟倒退，原计时进度保留");
            var old = previous == null ? CanvasEventCombination.State.empty() : previous.state();
            var step = snapshot.actions().step(actual, now, inputToken, old);
            if (step.next().equals(old)) continue;
            accepted = true;
            progress.put(key, new Progress(participant, target.target(), step.next()));
            if (step.fire()) pending.add(new Pending(request, participant, actor, target.target(), target.priority(), now, false,due));
        }
        if (accepted) {
            var counters=snapshot.counters();int format=snapshot.format();
            if(due!=null&&pending.stream().anyMatch(p->p.request().equals(request))){
                var debit=snapshot.budget().debit(counter(participant),now);
                if(!debit.accepted())throw new IllegalStateException("实际输入后储量发生变化，未保存等待");
                counters=countersWith(counterPlayer(participant),debit.next());format=FORMAT;
            }
            install(new Snapshot(format,snapshot.source(),snapshot.generation(),snapshot.activation(),snapshot.budget(),snapshot.actions(),counters,List.copyOf(progress.values()),pending,snapshot.legacy()));
        }
        return accepted;
    }

    public boolean hasDelays(){return cohortIndex.values().stream().anyMatch(g->g.getFirst().due()!=null&&!g.getFirst().executing());}
    public boolean cancellationPending(){return !cancellations.isEmpty();}
    public List<Ticket> delayed(long now){
        checkClock(now);return cohortIndex.values().stream().filter(g->g.getFirst().due()!=null&&!g.getFirst().executing()).map(g->ticket(g,now)).toList();
    }
    private Ticket ticket(List<Pending> group,long now){var first=group.getFirst();return new Ticket(first.request(),first.participant(),first.actor(),group.stream().map(r->new Audience(r.target(),r.priority())).toList(),now,first.due());}
    /** Range cancellation consumes the accepted wait, not another cost or a refund. Failed
     * persistence remains cancelled in-session, even if the actor re-enters before retry. */
    public void cancel(Ticket ticket){
        checkClock(ticket.now());
        var group=cohortIndex.get(ticket.request());if(group==null)return;
        validateTicket(ticket,group);if(group.getFirst().executing())throw new IllegalStateException("不确定的计时结算不能取消或重放");
        cancellations.add(ticket.request());flushCancellations();
    }
    private void flushCancellations(){
        if(cancellations.isEmpty())return;
        install(snapshot.contents(snapshot.counters(),snapshot.progress(),snapshot.pending().stream().filter(p->!cancellations.contains(p.request())).toList()));
        cancellations.clear();
    }

    /** Returns already accepted, funded actions, never clicks saved while underfunded.
     * a platform may defer an offline cohort and consider the other returned candidates.
     * Calling with no pending work does not enumerate players, advance counters, or save.
     */
    public List<Ticket> ready(long now) {
        checkClock(now);
        flushCancellations();
        if (now < nextCheck) return List.of();
        nextCheck = Long.MAX_VALUE; var ready = new ArrayList<Ticket>();var cancelled=new HashSet<UUID>();
        for (var group : cohortIndex.values()) {
            var first = group.getFirst();
            if (busy(first.participant())) continue;
            // A later edit/spend invalidates an unsettled action; future replenishment is not
            // another physical click. Failed I/O still preserves the old durable snapshot.
            if(first.due()==null&&!snapshot.budget().ready(balance(first.participant(),now))){cancelled.add(first.request());continue;}
            long due = Math.max(first.due()==null?now:first.due(), retryAfter.getOrDefault(first.request(), 0L));
            nextCheck = Math.min(nextCheck, due);
            if (due <= now) ready.add(ticket(group,now));
        }
        if(!cancelled.isEmpty()){
            long wake=nextCheck;install(snapshot.contents(snapshot.counters(),snapshot.progress(),snapshot.pending().stream().filter(p->!cancelled.contains(p.request())).toList()));nextCheck=wake;
        }
        return List.copyOf(ready);
    }

    /** Offline actors / unavailable native sources must not allocate snapshots every tick.
     * This backoff is transient; restoring a world immediately checks its saved due work.
     */
    public void defer(Ticket ticket, long retryTick) {
        if (retryTick <= ticket.now() || retryTick > CanvasTimeBudget.MAX_TICK)
            throw new IllegalArgumentException("重试时刻必须晚于本次检查");
        if (cohortIndex.containsKey(ticket.request())) { retryAfter.put(ticket.request(), retryTick); nextCheck = Long.MIN_VALUE; }
    }

    /** The output callback must be one rollback-capable transaction for the WHOLE audience.
     * Its exception means a definite no-output/rollback; suppressed errors mean uncertainty.
     * EXECUTING is saved first. A save failure after output leaves it frozen, never replayed.
     * This is crash containment, not a claim of atomicity across Minecraft world saves.
     */
    public boolean finish(Ticket ticket, Runnable outputs) {
        Objects.requireNonNull(ticket); Objects.requireNonNull(outputs); checkClock(ticket.now());
        var cohort = snapshot.pending().stream().filter(r -> r.request().equals(ticket.request())).toList();
        if (cohort.isEmpty()) return false;
        var first = cohort.getFirst();
        validateTicket(ticket,cohort);
        if(cancellations.contains(ticket.request()))return false;
        if (busy(first.participant())) return false;
        if (ticket.now() < first.created()) throw new IllegalArgumentException("计时不能先于动作结算");
        if(first.due()!=null&&ticket.now()<first.due())return false;
        UUID key = counterPlayer(first.participant()); var before = counterIndex.get(key);
        var debit = first.due()==null?snapshot.budget().debit(counter(first.participant()), ticket.now()):new CanvasTimeBudget.Debit(true,before);
        if (!debit.accepted()) {
            install(snapshot.contents(snapshot.counters(),snapshot.progress(),snapshot.pending().stream().filter(p->!p.request().equals(ticket.request())).toList()));
            return false; // credit changed: require a new actual input, never await a refill
        }
        // Reserve the debit in the executing snapshot. Effects that add to this same
        // balance see the post-consumption value and are not overwritten at completion.
        install(snapshot.contents(countersWith(key, debit.next()), snapshot.progress(), mark(ticket.request(), true)));
        UUID previousSettlement = settlingRequest; settlingRequest = ticket.request();
        try { outputs.run(); }
        catch (RuntimeException failure) {
            if (failure.getSuppressed().length == 0) try {
                install(snapshot.contents(countersWith(key, before), snapshot.progress(), mark(ticket.request(), false)));
            } catch (RuntimeException saveFailure) { failure.addSuppressed(saveFailure); }
            throw failure;
        }
        finally { settlingRequest = previousSettlement; }
        // Merge CURRENT other cohorts/counters, not the pre-callback snapshot. Reentrant
        // unrelated inputs may legitimately have arrived while native outputs ran.
        install(snapshot.contents(snapshot.counters(), snapshot.progress(), snapshot.pending().stream().filter(r -> !r.request().equals(ticket.request())).toList()));
        return true;
    }

    private void validateTicket(Ticket ticket,List<Pending> cohort){
        var first=cohort.getFirst();
        if(!Objects.equals(ticket.participant(),first.participant())||!Objects.equals(ticket.actor(),first.actor())||!Objects.equals(ticket.due(),first.due())
                ||!ticket.audience().equals(cohort.stream().map(r->new Audience(r.target(),r.priority())).toList()))
            throw new IllegalArgumentException("计时结算凭据与原参与者／接收者／延迟不一致");
    }

    private List<Pending> mark(UUID request, boolean executing) {
        return snapshot.pending().stream().map(r -> r.request().equals(request) ? r.mark(executing) : r).toList();
    }
    private UUID counterPlayer(UUID player) { return snapshot.budget().scope().equals("shared") ? null : player; }
    private boolean ownsSettlement(UUID player) {
        return settlingRequest != null && cohortIndex.getOrDefault(settlingRequest, List.of()).stream()
                .anyMatch(r -> Objects.equals(counterPlayer(r.participant()), counterPlayer(player)));
    }
    private List<Counter> countersWith(UUID key, CanvasTimeBudget.State value) {
        var counters = new ArrayList<>(snapshot.counters()); counters.removeIf(r -> Objects.equals(r.player(), key));
        if (value != null) counters.add(new Counter(key, value)); return List.copyOf(counters);
    }
    private void putCounter(UUID key, CanvasTimeBudget.State value) {
        install(snapshot.contents(countersWith(key, value), snapshot.progress(), snapshot.pending()));
    }
    private boolean busy(UUID player) {
        return busyCounters.contains(counterPlayer(player));
    }
    private CanvasTimeBudget.State counter(UUID player) {
        var state = counterIndex.get(counterPlayer(player));
        return state == null ? snapshot.budget().start(snapshot.activation()) : state;
    }
    private void install(Snapshot next) {
        if (saved && snapshot.equals(next)) return;
        if (writing) throw new IllegalStateException("计时存储不能在保存回调中重入");
        writing = true;
        try { save.accept(next); snapshot = next; saved = true; index(); nextCheck = Long.MIN_VALUE; }
        finally { writing = false; }
    }
    private void index() {
        counterIndex = new HashMap<>();progressIndex=new HashMap<>(); cohortIndex = new LinkedHashMap<>(); busyCounters = new HashSet<>();occupiedCounters=new HashSet<>();waitingParticipants=new HashSet<>();
        for (var counter : snapshot.counters()) counterIndex.put(counter.player(), counter.state());
        for(var progress:snapshot.progress())progressIndex.put(new Person(progress.participant(),progress.target()),progress);
        for (var row : snapshot.pending()) {
            if(row.due()==null)occupiedCounters.add(counterPlayer(row.participant()));else waitingParticipants.add(row.participant());
            cohortIndex.computeIfAbsent(row.request(), k -> new ArrayList<>()).add(row);
            if (row.executing()) busyCounters.add(counterPlayer(row.participant()));
        }
        retryAfter.keySet().retainAll(cohortIndex.keySet());
    }
    private void checkClock(long now) {
        if (now < snapshot.activation() || now > CanvasTimeBudget.MAX_TICK) throw new IllegalArgumentException("计时事件时刻无效或倒退");
    }
    private static void participant(CanvasTimeBudget budget, UUID player) {
        if (budget.scope().equals("player") && player == null)
            throw new IllegalArgumentException("个人计时需要实际参与玩家，不能借用范围接收者或观看者");
    }
}

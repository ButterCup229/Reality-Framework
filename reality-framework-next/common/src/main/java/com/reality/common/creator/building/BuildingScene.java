package com.reality.common.creator.building;

import com.reality.core.id.VariableId;
import com.reality.core.creator.player.PlayerIdentity;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/** Sparse, observer-selected structural snapshots. Functional blocks stay in the real world. */
public final class BuildingScene {
    public static final int LOWEST_PRIORITY=Integer.MIN_VALUE, MAX_SCENES=64;
    public record Pos(int x,int y,int z) {
        public Pos { if(Math.abs((long)x)>30_000_000||Math.abs((long)z)>30_000_000||y < -2048||y > 2047)throw new IllegalArgumentException("建筑坐标超出有效范围"); }
        public String key(){return x+","+y+","+z;}
        public static Pos parse(String key){
            if(key==null)throw new NullPointerException();
            int len=key.length();
            int c1=key.indexOf(',');
            if(c1<0)throw new IllegalArgumentException("建筑坐标无效");
            int c2=key.indexOf(',',c1+1);
            if(c2<0||key.indexOf(',',c2+1)!=-1)throw new IllegalArgumentException("建筑坐标无效");
            int x=parseIntStandard(key,0,c1);
            int y=parseIntStandard(key,c1+1,c2);
            int z=parseIntStandard(key,c2+1,len);
            var p=new Pos(x,y,z);
            if(!isCanonicalSegment(key,0,c1,x)||!isCanonicalSegment(key,c1+1,c2,y)||!isCanonicalSegment(key,c2+1,len,z)){
                throw new IllegalArgumentException("建筑坐标格式无效");
            }
            return p;
        }
        private static int parseIntStandard(String s,int start,int end){
            if(start>=end)throw new NumberFormatException("For input string: \"\"");
            int i=start;
            char first=s.charAt(i);
            boolean neg=(first=='-');
            if(neg||first=='+'){
                i++;
                if(i>=end)throw new NumberFormatException("For input string: \""+s.substring(start,end)+"\"");
            }
            int limit=neg?Integer.MIN_VALUE:-Integer.MAX_VALUE;
            int multmin=limit/10;
            int result=0;
            while(i<end){
                char ch=s.charAt(i++);
                int digit=Character.digit(ch,10);
                if(digit<0)throw new NumberFormatException("For input string: \""+s.substring(start,end)+"\"");
                if(result<multmin||result*10<limit+digit){
                    throw new NumberFormatException("For input string: \""+s.substring(start,end)+"\"");
                }
                result=result*10-digit;
            }
            return neg?result:-result;
        }
        private static boolean isCanonicalSegment(String s,int start,int end,int val){
            int len=end-start;
            if(len==0)return false;
            char first=s.charAt(start);
            if(first=='+')return false;
            if(first=='-'){
                if(val==0||len<=1||s.charAt(start+1)=='0')return false;
                for(int i=start+1;i<end;i++){
                    char c=s.charAt(i);
                    if(c<'0'||c>'9')return false;
                }
                return true;
            }
            if(first=='0')return len==1;
            for(int i=start;i<end;i++){
                char c=s.charAt(i);
                if(c<'0'||c>'9')return false;
            }
            return true;
        }
    }
    public record Box(Pos min,Pos max) {
        // Serialized names stay min/max, but authoring supplies two unordered corners.
        public Box { Objects.requireNonNull(min);Objects.requireNonNull(max);var a=min;var b=max;min=new Pos(Math.min(a.x,b.x),Math.min(a.y,b.y),Math.min(a.z,b.z));max=new Pos(Math.max(a.x,b.x),Math.max(a.y,b.y),Math.max(a.z,b.z)); }
        /** Saturation is only for progress estimates, never a range-size restriction. */
        public long volume(){try{return Math.multiplyExact(Math.multiplyExact(1L+max.x-min.x,1L+max.y-min.y),1L+max.z-min.z);}catch(ArithmeticException e){return Long.MAX_VALUE;}}
        /** Count intersected 16-cube sections, including clipped faces and corners. */
        public long sectionCount(){
            long x=1L+(max.x>>4)-(min.x>>4), y=1L+(max.y>>4)-(min.y>>4), z=1L+(max.z>>4)-(min.z>>4);
            try{return Math.multiplyExact(Math.multiplyExact(x,y),z);}catch(ArithmeticException overflow){return Long.MAX_VALUE;}
        }
        public boolean contains(Pos p){return p.x>=min.x&&p.x<=max.x&&p.y>=min.y&&p.y<=max.y&&p.z>=min.z&&p.z<=max.z;}
    }
    public record Condition(String source,String variable,String op,double value) {
        public Condition { if(!Set.of("world","player").contains(source)||!Set.of("<","<=","==","!=",">=",">","has","missing").contains(op)||!Double.isFinite(value)||variable==null)throw new IllegalArgumentException("建筑条件需要玩家／世界数值与有效比较");if(!variable.isEmpty())VariableId.parse(variable); }
        public boolean test(BiFunction<String,String,OptionalDouble> values){if(variable.isEmpty())return false;var v=values.apply(source,variable);if(op.equals("has"))return v.isPresent();if(op.equals("missing"))return v.isEmpty();if(v.isEmpty())return false;double x=v.getAsDouble();return switch(op){case "<"->x<value;case "<="->x<=value;case "=="->x==value;case "!="->x!=value;case ">="->x>=value;case ">"->x>value;default->false;};}
    }
    public record Phase(String id,String name,int priority,String mode,List<Condition> conditions,Box box,boolean empty,String interactionMode,String inventoryMode) {
        public Phase(String id,String name,int priority,String mode,List<Condition> conditions,Box box,boolean empty,String interactionMode){this(id,name,priority,mode,conditions,box,empty,interactionMode,"shared");}
        public Phase(String id,String name,int priority,String mode,List<Condition> conditions,Box box,boolean empty){this(id,name,priority,mode,conditions,box,empty,"view");}
        public Phase(String id,String name,int priority,String mode,List<Condition> conditions){this(id,name,priority,mode,conditions,null,false);}
        public Phase { interactionMode=BuildingScene.interactionMode(interactionMode);inventoryMode=BuildingScene.inventoryMode(inventoryMode);UUID.fromString(id);name=label(name);if(!Set.of("all","any").contains(mode))throw new IllegalArgumentException("建筑条件组合无效");conditions=List.copyOf(conditions);if(conditions.size()>32)throw new IllegalArgumentException("单状态最多 32 项条件"); }
        public boolean matches(BiFunction<String,String,OptionalDouble> values){return !conditions.isEmpty()&&(mode.equals("any")?conditions.stream().anyMatch(c->c.test(values)):conditions.stream().allMatch(c->c.test(values)));}
    }
    public record Check(String id,String name,int priority,String mode,List<Condition> conditions,String playerId) {
        public Check(String id,String name,int priority,String mode,List<Condition> conditions){this(id,name,priority,mode,conditions,"");}
        public Check { UUID.fromString(id);name=label(name);playerId=PlayerIdentity.normalize(playerId);if(!Set.of("all","any").contains(mode))throw new IllegalArgumentException("检查卡组合无效");conditions=List.copyOf(conditions);if(conditions.size()>32)throw new IllegalArgumentException("单检查卡最多 32 条条件"); }
        public boolean matches(BiFunction<String,String,OptionalDouble> values){
            if(!playerId.isEmpty()&&values.apply("identity",playerId).orElse(0)!=1)return false;
            return conditions.isEmpty()?!playerId.isEmpty():mode.equals("any")?conditions.stream().anyMatch(c->c.test(values)):conditions.stream().allMatch(c->c.test(values));
        }
    }
    public record Link(String id,String from,String to) {public Link {UUID.fromString(id);Objects.requireNonNull(from);Objects.requireNonNull(to);}}
    public record Flow(List<Check> checks,List<Link> links) {
        public Flow {checks=List.copyOf(checks);links=List.copyOf(links);if(checks.size()>64||links.size()>256)throw new IllegalArgumentException("建筑画板超过 64 张检查卡或 256 条连线");}
        void validate(List<Phase> phases){
            var nodes=new HashSet<String>();nodes.add("root");for(var p:phases)nodes.add(p.id());for(var c:checks)if(!nodes.add(c.id()))throw new IllegalArgumentException("建筑画板卡片 ID 重复");
            var ids=new HashSet<String>();var pairs=new HashSet<String>();
            for(var l:links)if(!ids.add(l.id())||!pairs.add(l.from()+":"+l.to())||!nodes.contains(l.from())||!nodes.contains(l.to())||l.from().equals(l.to()))throw new IllegalArgumentException("建筑连线无效：建筑 → 检查 → 建筑");
            var done=new HashSet<String>();for(var node:nodes)cycle(node,new HashSet<>(),done);
        }
        private void cycle(String id,Set<String> path,Set<String> done){if(done.contains(id))return;if(!path.add(id))throw new IllegalArgumentException("建筑检查连线不能循环");for(var l:links)if(l.to().equals(id))cycle(l.from(),path,done);path.remove(id);done.add(id);}
        private boolean startsAt(String id){
            boolean outgoing=false;
            for(var link:links){if(link.to().equals(id))return false;if(link.from().equals(id))outgoing=true;}
            return outgoing;
        }
        public List<String> starts(List<Phase> phases){
            var result=new ArrayList<String>();if(startsAt("root"))result.add("root");
            for(var phase:phases)if(startsAt(phase.id()))result.add(phase.id());return List.copyOf(result);
        }
        public String entry(List<Phase> phases){return entry(phases,false);}
        /** Observation queries need only the first entry, not a new stream/list graph
         * for every loaded column. Ordering and the no-entry fallback stay identical. */
        public String entry(List<Phase> phases,boolean rootRemoved){
            String first=startsAt("root")?"root":null;
            for(var phase:phases){String id=phase.id();if(first==null&&startsAt(id))first=id;}
            return first==null?(rootRemoved?"":"root"):first;
        }
        private record Reach(int priority,int depth){}
        private Map<String,Reach> reached(List<Phase> phases,BiFunction<String,String,OptionalDouble> values,boolean rootRemoved){
            String first=entry(phases,rootRemoved);if(first.isEmpty())return Map.of();var reached=new HashMap<String,Reach>();reached.put(first,new Reach(LOWEST_PRIORITY,0));
            var predicates=new HashMap<String,Check>();checks.forEach(c->predicates.put(c.id(),c));
            var pending=new LinkedHashSet<String>();if(!rootRemoved)pending.add("root");phases.forEach(p->pending.add(p.id()));pending.addAll(predicates.keySet());pending.remove(first);
            while(!pending.isEmpty()){boolean progress=false;for(var it=pending.iterator();it.hasNext();){String id=it.next();if(links.stream().anyMatch(l->l.to().equals(id)&&pending.contains(l.from())))continue;
                var best=links.stream().filter(l->l.to().equals(id)).map(l->reached.get(l.from())).filter(Objects::nonNull).max(Comparator.comparingInt(Reach::priority).thenComparingInt(Reach::depth));
                var check=predicates.get(id);if(best.isPresent()&&(check==null||check.matches(values)))reached.put(id,new Reach(check==null?best.get().priority():check.priority(),best.get().depth()+1));it.remove();progress=true;
            }if(!progress)throw new IllegalStateException("建筑连线含循环");}
            return reached;
        }
        /** All live branch results, highest card priority first. A successful later
         * building replaces its ancestors on that path, never its sibling results. */
        List<String> selectAll(List<Phase> phases,BiFunction<String,String,OptionalDouble> values,boolean rootRemoved,int rootPriority){
            var reached=reached(phases,values,rootRemoved);
            var predicates=new HashSet<String>();checks.forEach(c->predicates.add(c.id()));
            var superseded=new HashSet<String>();
            for(String id:reached.keySet())if(!predicates.contains(id)){
                var pending=new ArrayDeque<String>();pending.add(id);var visited=new HashSet<String>();
                while(!pending.isEmpty()){String child=pending.removeFirst();if(!visited.add(child))continue;
                    for(var link:links)if(link.to().equals(child)&&reached.containsKey(link.from())){superseded.add(link.from());pending.addLast(link.from());}
                }
            }
            var priorities=new HashMap<String,Integer>();priorities.put("root",rootPriority);phases.forEach(p->priorities.put(p.id(),p.priority()));
            return reached.keySet().stream().filter(id->!predicates.contains(id)&&!superseded.contains(id))
                    .sorted(Comparator.<String>comparingInt(priorities::get).reversed()
                            .thenComparing(Comparator.<String>comparingInt(id->reached.get(id).priority()).reversed())
                            .thenComparing(Comparator.<String>comparingInt(id->reached.get(id).depth()).reversed()).thenComparing(Comparator.naturalOrder())).toList();
        }
    }
    private static String interactionMode(String value){if(value==null)value="view";if(!Set.of("view","edit").contains(value))throw new IllegalArgumentException("建筑进入模式必须是查看或编辑");return value;}
    private static String inventoryMode(String value){if(value==null)value="shared";if(!Set.of("shared","card").contains(value))throw new IllegalArgumentException("容器数据必须是共享或本卡独立");return value;}
    public record Config(String id,String name,String dimension,Box box,int priority,List<Phase> phases,Flow flow,boolean empty,boolean rootRemoved,String interactionMode,String inventoryMode) {
        public Config(String id,String name,String dimension,Box box,int priority,List<Phase> phases,Flow flow,boolean empty,boolean rootRemoved,String interactionMode){this(id,name,dimension,box,priority,phases,flow,empty,rootRemoved,interactionMode,"shared");}
        public Config(String id,String name,String dimension,Box box,int priority,List<Phase> phases,Flow flow,boolean empty,boolean rootRemoved){this(id,name,dimension,box,priority,phases,flow,empty,rootRemoved,"view");}
        public Config(String id,String name,String dimension,Box box,int priority,List<Phase> phases,Flow flow,boolean empty){this(id,name,dimension,box,priority,phases,flow,empty,false);}
        public Config(String id,String name,String dimension,Box box,int priority,List<Phase> phases){this(id,name,dimension,box,priority,phases,null,false);}
        public Config { interactionMode=BuildingScene.interactionMode(interactionMode);inventoryMode=BuildingScene.inventoryMode(inventoryMode);UUID.fromString(id);name=label(name);if(dimension==null||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))throw new IllegalArgumentException("建筑维度无效");Objects.requireNonNull(box);phases=List.copyOf(phases);if(phases.size()>32||phases.stream().map(Phase::id).distinct().count()!=phases.size())throw new IllegalArgumentException("建筑状态重复或超过 32 个");if(flow!=null){flow.validate(phases);if(rootRemoved&&flow.links().stream().anyMatch(l->l.from().equals("root")||l.to().equals("root")))throw new IllegalArgumentException("连线引用了已删除的建筑卡");} }
        /** The highest visible card owns storage selection, independently of its play permissions. */
        public boolean isolatedInventory(String card){return (card.equals("base")?inventoryMode:phases.stream().filter(p->p.id().equals(card)).findFirst().orElseThrow(()->new IllegalArgumentException("建筑卡不存在")).inventoryMode()).equals("card");}
        public boolean editable(String card){return (card.equals("base")?interactionMode:phases.stream().filter(p->p.id().equals(card)).findFirst().orElseThrow(()->new IllegalArgumentException("建筑卡不存在")).interactionMode()).equals("edit");}
        public String entryCard(){String id=flow==null?(rootRemoved?"":"root"):flow.entry(phases,rootRemoved);return id.equals("root")?"base":id;}
        /** Single-card convenience for choosing an explicit editor/preview target. Runtime uses selectAll. */
        public String select(BiFunction<String,String,OptionalDouble> values){return selectAll(values).stream().findFirst().orElse("");}
        public List<String> selectAll(BiFunction<String,String,OptionalDouble> values){
            if(flow!=null)return flow.selectAll(phases,values,rootRemoved,priority).stream().map(id->id.equals("root")?"base":id).toList();
            var selected=phases.stream().filter(p->p.matches(values)).sorted(Comparator.comparingInt(Phase::priority).reversed().thenComparing(Phase::id)).map(Phase::id).toList();
            return selected.isEmpty()?(rootRemoved?List.of():List.of("base")):selected;
        }
        public Box boxFor(String phase){return phase.equals("base")?box:phases.stream().filter(p->p.id().equals(phase)).findFirst().map(p->p.box()==null?box:p.box()).orElseThrow(()->new IllegalArgumentException("建筑卡不存在"));}
        public int priorityFor(String card){
            return card.equals("base")?priority:phases.stream().filter(p->p.id().equals(card)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("建筑卡不存在")).priority();
        }
        public boolean emptyCard(String phase){return phase.equals("base")?empty:phases.stream().filter(p->p.id().equals(phase)).findFirst().orElseThrow(()->new IllegalArgumentException("建筑卡不存在")).empty();}
        public List<Condition> allConditions(){return flow==null?phases.stream().flatMap(p->p.conditions().stream()).toList():flow.checks().stream().flatMap(c->c.conditions().stream()).toList();}
    }
    public record Cell(String block) {
        public Cell {
            if(block==null||block.length()>512||!block.matches("[a-z0-9_.-]+:[a-z0-9_./-]+(?:\\[[a-z0-9_=,.-]+])?"))throw new IllegalArgumentException("建筑方块状态格式无效");
        }
    }
    private static final Cell AIR_CELL=new Cell("minecraft:air");
    /** Immutable source descriptor: equality compares slice identity, never thousands of cells. */
    public record ProjectionSlice(Map<String,Cell> original,Map<String,Cell> first,Map<String,Cell> selected,Box firstBox,Box box,boolean same,boolean firstEmpty,boolean empty){
        /** Reuse prepared bytes only when this exact highest layer owns the whole
         * section. Partial ranges and native-dependent gaps keep normal composition. */
        public com.reality.common.creator.building.cache.BuildingLayerCompiler.Compiled prepared(){
            var cells=same?first:selected;
            if(!(cells instanceof BuildingCellMap.Slice slice)||slice.size()!=4096||slice.prepared==null)return null;
            var section=slice.section();
            int x=section.x()<<4,y=section.y()<<4,z=section.z()<<4;var bounds=same?firstBox:box;
            if(!inside(bounds,x,y,z)||!inside(bounds,x+15,y+15,z+15)||!BuildingProjectionCells.fullSection(original,section))return null;
            return slice.prepared;
        }
        /** Source for a client-owned whole section. Missing cells may only be filled when
         * the selected card explicitly supplies air throughout the entire section. */
        public com.reality.common.creator.building.cache.BuildingLayerCompiler.Compiled preparedForClient(Pos section){
            var cells=same?first:selected;
            if(!(cells instanceof BuildingCellMap.Slice slice)||slice.prepared==null||!slice.inSection(section))return null;
            if(slice.size()!=4096 && !(same?firstEmpty:empty))return null;
            var bounds=same?firstBox:box;
            int x=section.x()<<4,y=section.y()<<4,z=section.z()<<4;
            return inside(bounds,x,y,z)&&inside(bounds,x+15,y+15,z+15)&&BuildingProjectionCells.fullSection(original,section)
                    ?slice.prepared:null;
        }
        /** Owned 4096-bit coordinate mask in x/z/y order. It includes the same
         * original and implicit-air coordinates used by this descriptor. */
        public BitSet positionMask(){return BuildingProjectionCells.positionMask(original);}
        /** Constant state at every coordinate inside the card's clipped box, with no
         * ownership outside it. A sparse set of recorded cells cannot prove this. */
        public Cell uniformBoxCell(Pos section){
            if(!same)return null;
            boolean filled=BuildingProjectionCells.fullSection(original,section)
                    ||firstEmpty&&original instanceof BuildingProjectionCells
                    &&BuildingProjectionCells.singleLayer(original,first,firstBox,true)
                    &&BuildingProjectionCells.supportsLocal(original,section);
            return filled?BuildingProjectionCells.uniform(first,section,firstEmpty?AIR_CELL:null):null;
        }
        /** Exact full-section constant, or null when a normal composition is needed.
         * This proves ownership too; equal native air outside coverage is not owned air. */
        public Cell uniformCell(Pos section){
            if(!BuildingProjectionCells.fullSection(original,section))return null;
            int x=section.x()<<4,y=section.y()<<4,z=section.z()<<4;
            if(!same){
                if(inside(box,x,y,z)&&inside(box,x+15,y+15,z+15)){
                    var value=BuildingProjectionCells.uniform(selected,section,empty?AIR_CELL:null);
                    if(value!=null)return value;
                }
                // A partly intersecting result may contain exceptions/default air.
                if(box.max.x>=x&&box.min.x<=x+15&&box.max.y>=y&&box.min.y<=y+15&&box.max.z>=z&&box.min.z<=z+15)return null;
            }
            if(!inside(firstBox,x,y,z)||!inside(firstBox,x+15,y+15,z+15))return null;
            return BuildingProjectionCells.uniform(first,section,firstEmpty?AIR_CELL:null);
        }
        /** Owned section-local projection for background bulk preparation. null requests the
         * generic visitor for nonstandard input maps; implicit air never allocates coordinate strings. */
        public Cell[] localCells(Pos section){
            if(!BuildingProjectionCells.supportsLocal(original,section)||!BuildingProjectionCells.supportsLocal(first,section)
                    ||!same&&!BuildingProjectionCells.supportsLocal(selected,section))return null;
            var uniform=uniformCell(section);
            if(uniform!=null){var cells=new Cell[4096];Arrays.fill(cells,uniform);return cells;}
            if(same&&BuildingProjectionCells.singleLayer(original,first,firstBox,firstEmpty)){
                var cells=BuildingProjectionCells.localCells(original,section);
                if(cells!=null)BuildingProjectionCells.clip(cells,section,firstBox);
                return cells;
            }
            var originals=BuildingProjectionCells.localCells(original,section);
            var initial=BuildingProjectionCells.localCells(first,section);
            var chosen=same?initial:BuildingProjectionCells.localCells(selected,section);
            if(originals==null||initial==null||chosen==null)return null;
            int sx=section.x()<<4,sy=section.y()<<4,sz=section.z()<<4;
            for(int i=0;i<4096;i++)if(originals[i]!=null){
                int x=sx+(i>>8),y=sy+(i&15),z=sz+((i>>4)&15);Cell value=null;
                if(inside(firstBox,x,y,z))value=initial[i]!=null?initial[i]:firstEmpty?AIR_CELL:originals[i];
                if(!same&&inside(box,x,y,z)){if(empty)value=AIR_CELL;if(chosen[i]!=null)value=chosen[i];}
                originals[i]=value;
            }
            return originals;
        }
        private static boolean inside(Box bounds,int x,int y,int z){return x>=bounds.min.x&&x<=bounds.max.x&&y>=bounds.min.y&&y<=bounds.max.y&&z>=bounds.min.z&&z<=bounds.max.z;}
        @Override public boolean equals(Object o){return o==this||o instanceof ProjectionSlice s&&BuildingProjectionCells.sameSource(original,s.original)&&first==s.first&&selected==s.selected&&firstBox.equals(s.firstBox)&&box.equals(s.box)&&same==s.same&&firstEmpty==s.firstEmpty&&empty==s.empty;}
        @Override public int hashCode(){return Objects.hash(BuildingProjectionCells.sourceHash(original),System.identityHashCode(first),System.identityHashCode(selected),firstBox,box,same,firstEmpty,empty);}
        /** Small overlays can retain exact changed positions without comparing a dense base. */
        public Set<Pos> sparseChanges(ProjectionSlice previous){
            // With the same fully blank backdrop, only the effective card's saved
            // cells can change. Replaying the implicit air would queue the whole
            // cuboid even if both cards differ at just one coordinate. Two blank
            // results may also share an unchanged entry outside their range.
            // Changed coverage and new original captures remain conservative.
            boolean blankBackdrop=(same?firstEmpty:empty)&&(previous.same?previous.firstEmpty:previous.empty)
                    &&firstBox.equals(box)&&previous.firstBox.equals(previous.box)&&box.equals(previous.box);
            boolean blankResults=!same&&empty&&!previous.same&&previous.empty&&box.equals(previous.box)
                    &&first==previous.first&&firstBox.equals(previous.firstBox)&&firstEmpty==previous.firstEmpty;
            if((blankBackdrop||blankResults)&&BuildingProjectionCells.sameCoverage(original,previous.original)){
                var nextCells=same?first:selected;
                var previousCells=previous.same?previous.first:previous.selected;
                if(nextCells==previousCells)return Set.of();
                nextCells=blankOverrides(nextCells);previousCells=blankOverrides(previousCells);
                if(nextCells==previousCells)return Set.of();
                if(nextCells.size()+previousCells.size()>256)return null;
                var keys=new HashSet<String>(nextCells.keySet());keys.addAll(previousCells.keySet());
                return changedPositions(previous,keys);
            }
            if(!BuildingProjectionCells.sameSource(original,previous.original)||first!=previous.first||!firstBox.equals(previous.firstBox)||firstEmpty!=previous.firstEmpty||!same&&empty||!previous.same&&previous.empty)return null;
            if((same?0:selected.size())+(previous.same?0:previous.selected.size())>256)return null;
            var keys=new HashSet<String>();if(!same)keys.addAll(selected.keySet());if(!previous.same)keys.addAll(previous.selected.keySet());
            return changedPositions(previous,keys);
        }
        private static Map<String,Cell> blankOverrides(Map<String,Cell> cells){
            // Axiom can record all 4096 air cells explicitly. The immutable
            // slice's existing kind summary proves these add no exceptions;
            // cave_air/void_air retain their exact states and do not qualify.
            if(cells.size()>256&&cells instanceof BuildingCellMap.Slice slice&&slice.kinds().equals(Set.of(AIR_CELL)))return Map.of();
            return cells;
        }
        private Set<Pos> changedPositions(ProjectionSlice previous,Set<String> keys){
            var changes=new HashSet<Pos>();for(String key:keys){var p=Pos.parse(key);if(!Objects.equals(at(p),previous.at(p)))changes.add(p);}return changes;
        }
        private Cell at(Pos p){String key=p.key();var real=original.get(key);if(real==null)return null;Cell value=null;if(firstBox.contains(p))value=first.getOrDefault(key,firstEmpty?AIR_CELL:real);if(!same&&box.contains(p)){if(empty)value=AIR_CELL;value=selected.getOrDefault(key,value);}return value;}
        public void visit(java.util.function.BiConsumer<Pos,Cell> consumer){
            for(var cell:original.entrySet()){
                var pos=Pos.parse(cell.getKey());Cell value=null;
                if(firstBox.contains(pos)){value=first.get(cell.getKey());if(value==null)value=firstEmpty?AIR_CELL:cell.getValue();}
                if(!same&&box.contains(pos)){if(empty)value=AIR_CELL;var next=selected.get(cell.getKey());if(next!=null)value=next;}
                if(value!=null)consumer.accept(pos,value);
            }
        }
    }
    public record Recording(Config config,Map<String,Cell> original,Map<String,Cell> base,Map<String,Map<String,Cell>> states,Map<String,Box> initialized) {
        public Recording(Config config,Map<String,Cell> original,Map<String,Cell> base,Map<String,Map<String,Cell>> states){this(config,original,base,states,Map.of());}
        public Recording { Objects.requireNonNull(config);boolean trusted=original instanceof BuildingCellMap&&base instanceof BuildingCellMap&&states.values().stream().allMatch(BuildingCellMap.class::isInstance);initialized=initialized==null?Map.of():Map.copyOf(initialized);original=palette(original);base=palette(base);var copy=new LinkedHashMap<String,Map<String,Cell>>();states.forEach((k,v)->{UUID.fromString(k);copy.put(k,palette(v));});states=Map.copyOf(copy);if(states.size()>32||!trusted&&!original.keySet().containsAll(base.keySet()))throw new IllegalArgumentException("建筑状态过多或缺少原始值");if(!trusted)for(var map:states.values())if(!original.keySet().containsAll(map.keySet()))throw new IllegalArgumentException("建筑状态缺少原始值"); }
        public static Recording empty(Config config){return new Recording(config,Map.of(),Map.of(),Map.of());}
        public Recording configure(Config next){if(!next.id.equals(config.id))throw new IllegalArgumentException("不能替换建筑身份");if(!original.isEmpty()&&!next.dimension.equals(config.dimension))throw new IllegalArgumentException("已录制建筑不能直接换维度，请新建另一建筑");return next.equals(config)?this:new Recording(next,original,base,states,initialized);}
        /** Remove only named cards from this snapshot; do not publish unrelated draft changes. */
        public Recording removeCards(Set<String> ids){
            var phases=config.phases().stream().filter(p->!ids.contains(p.id())).toList();
            var flow=config.flow()==null?null:new Flow(config.flow().checks().stream().filter(c->!ids.contains(c.id())).toList(),config.flow().links().stream().filter(l->!ids.contains(l.from().equals("root")?"base":l.from())&&!ids.contains(l.to().equals("root")?"base":l.to())).toList());
            var c=new Config(config.id(),config.name(),config.dimension(),config.box(),config.priority(),phases,flow,config.empty(),config.rootRemoved()||ids.contains("base"),config.interactionMode(),config.inventoryMode());
            var remaining=new LinkedHashMap<>(states);ids.forEach(remaining::remove);var initialized=new LinkedHashMap<>(this.initialized);ids.forEach(initialized::remove);
            return new Recording(c,original,ids.contains("base")?BuildingCellMap.copyOf(Map.of()):base,remaining,initialized);
        }
        public Recording edit(String phase,Pos p,String actual,String next){return edit(phase,p,new Cell(actual),new Cell(next));}
        public Recording edit(String phase,Pos p,Cell actual,Cell next){
            return capture(phase,Map.of(p.key(),actual),Map.of(p.key(),next));
        }
        /** Batch capture is all-or-nothing; never copy the entire recording for each scanned cell. */
        public Recording capture(String phase,Map<String,Cell> actual,Map<String,Cell> next){
            if(!phase.equals("base")&&config.phases.stream().noneMatch(s->s.id.equals(phase)))throw new IllegalArgumentException("建筑状态不存在");
            if(actual instanceof BuildingCellMap a&&next instanceof BuildingCellMap n){
                if(!a.samePositions(n))throw new IllegalArgumentException("建筑快照缺少原始格子");
                if(!n.inside(config.boxFor(phase)))throw new IllegalArgumentException("不在这张建筑卡的范围内");
            }else{
                if(!actual.keySet().equals(next.keySet()))throw new IllegalArgumentException("建筑快照缺少原始格子");
                for(var e:next.entrySet()){if(!config.boxFor(phase).contains(Pos.parse(e.getKey())))throw new IllegalArgumentException("不在这张建筑卡的范围内");Objects.requireNonNull(e.getValue());Objects.requireNonNull(actual.get(e.getKey()));}
            }
            var previous=phase.equals("base")?base:states.getOrDefault(phase,Map.of());
            var originals=BuildingCellMap.copyOf(original).with(actual,true);var edits=BuildingCellMap.copyOf(previous).with(next,false);
            if(originals==original&&edits==previous)return this;
            var s=new LinkedHashMap<>(states);if(!phase.equals("base"))s.put(phase,edits);return new Recording(config,originals,phase.equals("base")?edits:base,s,initialized);
        }
        /** Imported cards are marked after a complete scan; blank cards declare air without a scan. */
        public boolean initialized(String card){var done=initialized.get(card);var box=config.boxFor(card);return done!=null&&done.contains(box.min())&&done.contains(box.max());}
        public Recording markInitialized(String card){if(initialized(card))return this;var next=new LinkedHashMap<>(initialized);next.put(card,config.boxFor(card));return new Recording(config,original,base,states,next);}
        /** A blank card can reuse the coordinate baseline; its missing cells already mean air. */
        public Recording initializeFromKnownRange(String card){if(initialized(card))return this;var box=config.boxFor(card);return config.emptyCard(card)&&initialized.values().stream().anyMatch(done->done.contains(box.min())&&done.contains(box.max()))?markInitialized(card):this;}
        public Map<String,Cell> selectedCells(String phase){
            var result=new LinkedHashMap<String,Cell>();var air=new Cell("minecraft:air");
            if(phase.isEmpty())return Map.of();String first=config.entryCard();if(first.isEmpty())first=phase;var firstBox=config.boxFor(first);var firstCells=first.equals("base")?base:states.getOrDefault(first,Map.of());
            for(var e:original.entrySet())if(firstBox.contains(Pos.parse(e.getKey())))result.put(e.getKey(),firstCells.getOrDefault(e.getKey(),config.emptyCard(first)?air:e.getValue()));
            if(!phase.equals(first)){
                var box=config.boxFor(phase);
                if(config.emptyCard(phase))for(String key:original.keySet())if(box.contains(Pos.parse(key)))result.put(key,air);
                (phase.equals("base")?base:states.getOrDefault(phase,Map.of())).forEach((k,v)->{if(box.contains(Pos.parse(k)))result.put(k,v);});
            }
            return Map.copyOf(result);
        }
        /** Resolve a coordinate, including implicit air beyond the stored-only selectedCells map. */
        public Cell selectedCell(String phase,Pos pos){
            return selectionLookup(phase).apply(pos);
        }
        /** Freeze graph/range resolution once for a batch of coordinate reads. */
        public java.util.function.Function<Pos,Cell> selectionLookup(String phase){
            if(phase.isEmpty())return p->null;String entry=config.entryCard(),first=entry.isEmpty()?phase:entry;
            var firstBox=config.boxFor(first);var box=config.boxFor(phase);boolean same=phase.equals(first),firstEmpty=config.emptyCard(first),empty=config.emptyCard(phase);
            var firstCells=first.equals("base")?base:states.getOrDefault(first,Map.of());var phaseCells=phase.equals("base")?base:states.getOrDefault(phase,Map.of());
            return pos->{String key=pos.key();var real=original.get(key);Cell result=null;
                if((real!=null||firstEmpty)&&firstBox.contains(pos))result=firstCells.getOrDefault(key,firstEmpty?AIR_CELL:real);
                if(!same&&box.contains(pos)){if(empty)result=AIR_CELL;var value=phaseCells.get(key);if(value!=null)result=value;}
                return result;
            };
        }
        /** Only this result's authored coverage. The board entry is composed once
         * below all results, otherwise one sibling's fallback can hide another. */
        public java.util.function.Function<Pos,Cell> cardLookup(String card){
            var box=config.boxFor(card);boolean empty=config.emptyCard(card);
            var cells=card.equals("base")?base:states.getOrDefault(card,Map.of());
            return pos->box.contains(pos)?cells.getOrDefault(pos.key(),empty?AIR_CELL:null):null;
        }
        public Map<String,ProjectionSlice> cardProjectionSlices(String card,Collection<Pos> observedSections){
            var box=config.boxFor(card);boolean empty=config.emptyCard(card);
            var slices=BuildingCellMap.copyOf(card.equals("base")?base:states.getOrDefault(card,Map.of())).storageSlices();
            var sections=new HashSet<String>(slices.keySet());
            if(empty){sections.addAll(storedSections());for(var section:observedSections)sections.add(section.key());}
            var result=new HashMap<String,ProjectionSlice>();
            for(String key:sections){var section=Pos.parse(key);int x=section.x()<<4,y=section.y()<<4,z=section.z()<<4;
                if(x>box.max.x||x+15<box.min.x||y>box.max.y||y+15<box.min.y||z>box.max.z||z+15<box.min.z)continue;
                Map<String,Cell> cells=slices.containsKey(key)?slices.get(key):Map.of();
                var coverage=empty?BuildingProjectionCells.cover(cells,section,box,null):cells;
                result.put(key,new ProjectionSlice(coverage,cells,cells,box,box,true,empty,empty));
            }
            return Collections.unmodifiableMap(result);
        }
        /** Freeze card/box lookup once per projection, not once per coordinate. Work slice by
         * slice so each lookup uses the immutable local map instead of reparsing its section. */
        public void visitSelected(String phase,boolean fallback,java.util.function.BiConsumer<Pos,Cell> consumer){
            if(phase.isEmpty())return;String entry=config.entryCard();String first=entry.isEmpty()?phase:entry;
            var firstBox=config.boxFor(first);var box=config.boxFor(phase);boolean same=phase.equals(first),firstEmpty=config.emptyCard(first),empty=config.emptyCard(phase);
            var firstSlices=BuildingCellMap.copyOf(first.equals("base")?base:states.getOrDefault(first,Map.of())).storageSlices();
            var phaseSlices=BuildingCellMap.copyOf(phase.equals("base")?base:states.getOrDefault(phase,Map.of())).storageSlices();
            for(var section:BuildingCellMap.copyOf(original).storageSlices().entrySet()){
                Map<String,Cell> initial=firstSlices.getOrDefault(section.getKey(),null),selected=phaseSlices.getOrDefault(section.getKey(),null);
                for(var cell:section.getValue().entrySet()){
                    var pos=Pos.parse(cell.getKey());Cell value=null;
                    if(firstBox.contains(pos)){value=initial==null?null:initial.get(cell.getKey());if(value==null)value=firstEmpty?AIR_CELL:cell.getValue();}
                    if(!same&&box.contains(pos)){if(empty)value=AIR_CELL;var next=selected==null?null:selected.get(cell.getKey());if(next!=null)value=next;}
                    if(value==null&&fallback)value=cell.getValue();if(value!=null)consumer.accept(pos,value);
                }
            }
        }
        /** Immutable stored section keys, used to compose overlapping cards without world reads. */
        public Set<String> storedSections(){return BuildingCellMap.copyOf(original).storageSlices().keySet();}
        /** Section index only. Native block states are resolved lazily for the requested section. */
        public Map<String,ProjectionSlice> projectionSlices(String phase){
            if(phase.isEmpty())return Map.of();String entry=config.entryCard(),first=entry.isEmpty()?phase:entry;
            var firstBox=config.boxFor(first);var box=config.boxFor(phase);boolean same=phase.equals(first);
            var firstSlices=BuildingCellMap.copyOf(first.equals("base")?base:states.getOrDefault(first,Map.of())).storageSlices();
            var phaseSlices=BuildingCellMap.copyOf(phase.equals("base")?base:states.getOrDefault(phase,Map.of())).storageSlices();
            var result=new HashMap<String,ProjectionSlice>();
            for(var section:BuildingCellMap.copyOf(original).storageSlices().entrySet()){
                var s=Pos.parse(section.getKey());int x=s.x()*16,y=s.y()*16,z=s.z()*16;
                boolean intersectsFirst=x<=firstBox.max.x&&x+15>=firstBox.min.x&&y<=firstBox.max.y&&y+15>=firstBox.min.y&&z<=firstBox.max.z&&z+15>=firstBox.min.z;
                boolean intersectsPhase=!same&&x<=box.max.x&&x+15>=box.min.x&&y<=box.max.y&&y+15>=box.min.y&&z<=box.max.z&&z+15>=box.min.z;
                if(intersectsFirst||intersectsPhase){
                    Map<String,Cell> initial=firstSlices.containsKey(section.getKey())?firstSlices.get(section.getKey()):Map.of(),selected=phaseSlices.containsKey(section.getKey())?phaseSlices.get(section.getKey()):Map.of();
                    boolean unchanged=same||!intersectsPhase||!config.emptyCard(phase)&&selected.isEmpty();
                    result.put(section.getKey(),new ProjectionSlice(section.getValue(),initial,unchanged?initial:selected,firstBox,unchanged?firstBox:box,unchanged,config.emptyCard(first),unchanged?config.emptyCard(first):config.emptyCard(phase)));
                }
            }
            return Collections.unmodifiableMap(result);
        }
        /** Whether this observed column needs implicit air in addition to stored slices.
         * Fully captured columns keep the shared, observation-independent projection. */
        public boolean needsObservedColumn(String phase,int x,int z,int minSection,int maxSection){
            if(phase.isEmpty())return false;
            String entry=config.entryCard(),first=entry.isEmpty()?phase:entry;
            var originals=BuildingCellMap.copyOf(original).storageSlices();
            for(String card:phase.equals(first)?List.of(first):List.of(first,phase)){
                if(!config.emptyCard(card))continue;
                var box=config.boxFor(card);
                if(x<(box.min.x>>4)||x>(box.max.x>>4)||z<(box.min.z>>4)||z>(box.max.z>>4))continue;
                for(int y=Math.max(minSection,box.min.y>>4);y<Math.min(maxSection,(box.max.y>>4)+1);y++){
                    var section=new Pos(x,y,z);var cells=originals.get(section.key());
                    if(cells==null)return true;
                    if(!cells.containsBox(section,box))return true;
                }
            }
            return false;
        }
        /** Add blank-range coverage only for sections the caller is observing. This
         * avoids reading remote chunks or materializing a whole cuboid of air. */
        public Map<String,ProjectionSlice> projectionSlices(String phase,Collection<Pos> observedSections){
            var stored=projectionSlices(phase);if(phase.isEmpty()||observedSections.isEmpty())return stored;
            String entry=config.entryCard(),first=entry.isEmpty()?phase:entry;
            boolean same=phase.equals(first),firstEmpty=config.emptyCard(first),empty=config.emptyCard(phase);
            if(!firstEmpty&&(same||!empty))return stored;
            var firstBox=config.boxFor(first);var box=config.boxFor(phase);
            var originals=BuildingCellMap.copyOf(original).storageSlices();
            var firstSlices=BuildingCellMap.copyOf(first.equals("base")?base:states.getOrDefault(first,Map.of())).storageSlices();
            var selectedSlices=BuildingCellMap.copyOf(phase.equals("base")?base:states.getOrDefault(phase,Map.of())).storageSlices();
            var result=new HashMap<>(stored);
            for(var section:observedSections){
                int x=section.x()<<4,y=section.y()<<4,z=section.z()<<4;
                boolean inFirst=firstEmpty&&x<=firstBox.max.x&&x+15>=firstBox.min.x&&y<=firstBox.max.y&&y+15>=firstBox.min.y&&z<=firstBox.max.z&&z+15>=firstBox.min.z;
                boolean inSelected=!same&&empty&&x<=box.max.x&&x+15>=box.min.x&&y<=box.max.y&&y+15>=box.min.y&&z<=box.max.z&&z+15>=box.min.z;
                if(!inFirst&&!inSelected)continue;
                String key=section.key();Map<String,Cell> originalCells=originals.containsKey(key)?originals.get(key):Map.of();
                var covered=BuildingProjectionCells.cover(originalCells,section,firstEmpty?firstBox:null,!same&&empty?box:null);
                if(covered==originalCells)continue;
                Map<String,Cell> firstCells=firstSlices.containsKey(key)?firstSlices.get(key):Map.of();
                Map<String,Cell> selected=selectedSlices.containsKey(key)?selectedSlices.get(key):Map.of();
                result.put(key,new ProjectionSlice(covered,firstCells,same?firstCells:selected,firstBox,box,same,firstEmpty,empty));
            }
            return Collections.unmodifiableMap(result);
        }
        public Map<String,Cell> cardCells(String phase){var box=config.boxFor(phase);var result=new LinkedHashMap<String,Cell>();selectedCells(phase).forEach((k,v)->{if(box.contains(Pos.parse(k)))result.put(k,v);});return Map.copyOf(result);}
        /** A manually elevated entry can win against other boards only at cells
         * its own active results did not replace. Normally no clipping is needed. */
        public Map<String,ProjectionSlice> entryBackdrop(String card,Collection<Pos> sections,List<String> replacing){
            var entry=projectionSlices(card,sections);
            if(replacing.isEmpty())return entry;
            var covered=new HashMap<String,BitSet>();
            for(String child:replacing){
                var box=config.boxFor(child);
                cardProjectionSlices(child,sections).forEach((key,layer)->{
                    if(!entry.containsKey(key))return;
                    var sec=Pos.parse(key);int x=sec.x()<<4,y=sec.y()<<4,z=sec.z()<<4;
                    var bits=layer.positionMask();
                    if(!box.contains(new Pos(x,y,z))||!box.contains(new Pos(x+15,y+15,z+15)))
                        for(int i=bits.nextSetBit(0);i>=0;i=bits.nextSetBit(i+1))
                            if(!box.contains(new Pos(x+(i>>8),y+(i&15),z+((i>>4)&15))))bits.clear(i);
                    if(!bits.isEmpty())covered.computeIfAbsent(key,k->new BitSet(4096)).or(bits);
                });
            }
            if(covered.isEmpty())return entry;
            var result=new HashMap<>(entry);
            covered.forEach((key,bits)->{
                if(bits.cardinality()==4096){result.remove(key);return;}
                var sec=Pos.parse(key);var min=new Pos(sec.x()<<4,sec.y()<<4,sec.z()<<4);
                var cells=new Cell[4096];
                entry.get(key).visit((p,cell)->{
                    int x=p.x()&15,y=p.y()&15,z=p.z()&15;
                    if(!bits.get(x<<8|z<<4|y))cells[x<<8|y<<4|z]=cell;
                });
                var rest=BuildingCellMap.Slice.compact(min,cells);
                if(rest.isEmpty()){result.remove(key);return;}
                var box=config.boxFor(card);
                result.put(key,new ProjectionSlice(rest,rest,rest,box,box,true,false,false));
            });
            return result;
        }
        /** Stored non-air candidates in one naturally loaded column. Functional
         * reconciliation must not enumerate every machine in a large building per load. */
        public Set<Pos> functionalCandidatesInColumn(int x,int z,int minSection,int maxSection,Predicate<Cell> predicate){
            var result=new HashSet<Pos>();var maps=new ArrayList<Map<String,Cell>>();maps.add(original);maps.add(base);maps.addAll(states.values());
            for(var map:maps){
                var slices=BuildingCellMap.copyOf(map).storageSlices();
                for(int y=minSection;y<maxSection;y++){
                    var slice=slices.get(BuildingCellMap.section(x,y,z));
                    if(slice!=null&&slice.kinds().stream().anyMatch(predicate))slice.forEach((key,cell)->{if(predicate.test(cell))result.add(Pos.parse(key));});
                }
            }
            return Set.copyOf(result);
        }
        /** Upload validation needs block kinds, not a full projection of every card. */
        public Set<Cell> cellKinds(){var result=new HashSet<Cell>();result.addAll(BuildingCellMap.copyOf(original).kinds());result.addAll(BuildingCellMap.copyOf(base).kinds());for(var cells:states.values())result.addAll(BuildingCellMap.copyOf(cells).kinds());return Set.copyOf(result);}
        /** Equivalent to filtering cardCells, without allocating a full-building temporary map. */
        public Map<String,Cell> matchingCardCells(String phase,Predicate<Cell> predicate){
            var box=config.boxFor(phase);String first=config.entryCard();if(first.isEmpty())first=phase;
            var candidates=new HashSet<String>();java.util.function.BiConsumer<String,Cell> collect=(key,cell)->candidates.add(key);
            BuildingCellMap.copyOf(original).forEachMatching(predicate,collect);
            BuildingCellMap.copyOf(first.equals("base")?base:states.getOrDefault(first,Map.of())).forEachMatching(predicate,collect);
            if(!phase.equals(first))BuildingCellMap.copyOf(phase.equals("base")?base:states.getOrDefault(phase,Map.of())).forEachMatching(predicate,collect);
            // Empty cards synthesize air; support arbitrary predicates, including ones matching air.
            var air=new Cell("minecraft:air");if(predicate.test(air)&&(config.emptyCard(first)||config.emptyCard(phase)))candidates.addAll(original.keySet());
            var result=new LinkedHashMap<String,Cell>();for(String key:candidates){var pos=Pos.parse(key);if(!box.contains(pos))continue;var cell=selectedCell(phase,pos);if(cell!=null&&predicate.test(cell))result.put(key,cell);}return Collections.unmodifiableMap(result);
        }
        public long blockCount(String phase){return cardCells(phase).values().stream().filter(cell->!Set.of("minecraft:air","minecraft:cave_air","minecraft:void_air").contains(cell.block())).count();}
        public Recording copyCard(String target, Recording source, String from) {
            if (!config.dimension().equals(source.config.dimension())) throw new IllegalArgumentException("复制建筑卡不能跨维度绑定原位置");
            var targetBox = config.boxFor(target);
            var sourceBox = source.config.boxFor(from);
            var copied = BuildingCardCopy.capture(this, target, targetBox, source, from, sourceBox);
            return source.initialized(from) && sourceBox.contains(targetBox.min()) && sourceBox.contains(targetBox.max())
                    ? copied.markInitialized(target) : copied;
        }
        public Map<String,String> selected(String phase){var result=new LinkedHashMap<String,String>();selectedCells(phase).forEach((k,v)->result.put(k,v.block));return Map.copyOf(result);}
    }
    private static String label(String s){if(s==null||s.isBlank()||s.length()>100)throw new IllegalArgumentException("建筑／状态名称需为 1–100 字");return s;}
    private static Map<String,Cell> palette(Map<String,Cell> source){Objects.requireNonNull(source,"建筑记录缺失");if(source instanceof BuildingCellMap)return source;for(var e:source.entrySet()){Pos.parse(e.getKey());Objects.requireNonNull(e.getValue(),"建筑格子缺失");}return BuildingCellMap.copyOf(source);}
    private BuildingScene(){}
}

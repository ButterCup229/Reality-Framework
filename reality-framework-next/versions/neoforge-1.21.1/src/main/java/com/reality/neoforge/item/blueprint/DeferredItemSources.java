package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.common.creator.trigger.CanvasItemLocationStore.Location;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Loaded, explicitly writable storage only. Never opens a container, loads a chunk, or reads an offline player. */
public final class DeferredItemSources {
    public static final int MAX_SCANNED_SLOTS=32768,MAX_NESTING=8;
    private record Address(Object container,int slot) {
        @Override public boolean equals(Object other){return other instanceof Address a&&container==a.container&&slot==a.slot;}
        @Override public int hashCode(){return System.identityHashCode(container)*31+slot;}
    }
    private static final class Root {
        final Address address;final Supplier<ItemStack> read;final BooleanSupplier available;final Runnable changed;
        final Supplier<CanvasRegion.Position> position;
        final ItemStack actual;ItemStack baseline;
        final Set<UUID> identities=new HashSet<>();boolean scanned;
        Root(Address address,Supplier<ItemStack> read,BooleanSupplier available,Runnable changed,Supplier<CanvasRegion.Position> position){
            this.address=address;this.read=read;this.available=available;this.changed=changed;this.position=position;
            actual=read.get();baseline=actual.copy();
        }
        boolean current(){return available.getAsBoolean()&&read.get()==actual&&ItemStack.matches(actual,baseline);}
    }
    /** Both standard immutable storage components can coexist on an item. Keep their paths
     * distinct and never change an unrelated sibling component during writeback/rollback. */
    private enum Contents {
        CONTAINER, BUNDLE;
        int size(ItemStack value){return switch(this){
            case CONTAINER->{var c=value.get(DataComponents.CONTAINER);yield c==null?0:c.getSlots();}
            case BUNDLE->{var c=value.get(DataComponents.BUNDLE_CONTENTS);yield c==null?0:c.size();}
        };}
        ItemStack get(ItemStack value,int index){
            if(index<0||index>=size(value))throw new IllegalStateException("嵌套物品路径已失效");
            return this==CONTAINER?value.get(DataComponents.CONTAINER).getStackInSlot(index):value.get(DataComponents.BUNDLE_CONTENTS).getItemUnsafe(index);
        }
        void replace(ItemStack value,List<ItemStack> items){
            if(this==CONTAINER)value.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(items));
            else value.set(DataComponents.BUNDLE_CONTENTS,new BundleContents(items));
        }
        void copyComponent(ItemStack from,ItemStack to){
            if(this==CONTAINER){var c=from.get(DataComponents.CONTAINER);if(c==null)to.remove(DataComponents.CONTAINER);else to.set(DataComponents.CONTAINER,c);}
            else{var c=from.get(DataComponents.BUNDLE_CONTENTS);if(c==null)to.remove(DataComponents.BUNDLE_CONTENTS);else to.set(DataComponents.BUNDLE_CONTENTS,c);}
        }
    }
    private static final List<Contents> CONTENTS=List.of(Contents.CONTAINER,Contents.BUNDLE);
    private record NestedSlot(Contents contents,int index){}
    private record Match(Root root,List<NestedSlot> path){}
    public static final class Scan {
        private final List<Root> roots;private final Map<UUID,List<Match>> matches;
        private final boolean complete;private final String diagnostic;private final int visited;private final BooleanSupplier topology;
        private final Set<UUID> unavailable;private final Map<Location,Set<UUID>> observations;
        private Scan(List<Root> roots,Map<UUID,List<Match>> matches,boolean complete,String diagnostic,int visited,BooleanSupplier topology,Set<UUID> unavailable,Map<Location,Set<UUID>> observations){
            this.roots=List.copyOf(roots);var copy=new HashMap<UUID,List<Match>>();matches.forEach((id,rows)->copy.put(id,List.copyOf(rows)));this.matches=Map.copyOf(copy);
            this.complete=complete;this.diagnostic=diagnostic;this.visited=visited;this.topology=topology;
            this.unavailable=Set.copyOf(unavailable);this.observations=Map.copyOf(observations);
        }
        public boolean complete(){return complete&&unavailable.isEmpty();}
        public boolean complete(UUID identity){return complete&&!unavailable.contains(identity);}
        public Map<Location,Set<UUID>> observations(){return observations;}
        public String diagnostic(){return diagnostic;}
        public int visited(){return visited;}
        public boolean current(){return topology.getAsBoolean()&&roots.stream().allMatch(Root::current);}
        public List<SourceLease> find(UUID identity){
            if(!current())return List.of();return findValidated(identity);
        }
        /** Caller just checked this batch snapshot on the owning server thread. */
        List<SourceLease> findValidated(UUID identity){
            if(!complete(identity))return List.of();var result=new ArrayList<SourceLease>();
            for(var match:matches.getOrDefault(identity,List.of()))result.add(new SourceLease(match.root(),match.path(),identity));return List.copyOf(result);
        }
        public void committed(SourceLease lease){if(lease.applied){lease.assertAfter();lease.root.baseline=lease.root.actual.copy();}}
    }
    public static Scan incomplete(String reason){return new Scan(List.of(),Map.of(),false,reason,0,()->true,Set.of(),Map.of());}
    public static Scan scan(MinecraftServer server,Set<UUID> wanted){return scan(server,wanted,MAX_SCANNED_SLOTS,MAX_NESTING);}
    public static Scan scan(MinecraftServer server,Set<UUID> wanted,Map<Location,Set<UUID>> known){return scan(server,wanted,MAX_SCANNED_SLOTS,MAX_NESTING,known);}
    /** Explicit smaller budgets are useful for deterministic tests without allocating giant inventories. */
    public static Scan scan(MinecraftServer server,Set<UUID> wanted,int slotBudget,int depthBudget){
        return scan(server,wanted,slotBudget,depthBudget,Map.of());
    }
    private static Scan scan(MinecraftServer server,Set<UUID> wanted,int slotBudget,int depthBudget,Map<Location,Set<UUID>> known){
        return scan(server,wanted,slotBudget,depthBudget,known,List.of(),()->true);
    }
    static Scan scan(MinecraftServer server,Set<UUID> wanted,Map<Location,Set<UUID>> known,List<ItemEntity> carriers,BooleanSupplier carrierTopology){
        return scan(server,wanted,MAX_SCANNED_SLOTS,MAX_NESTING,known,carriers,carrierTopology);
    }
    private static Scan scan(MinecraftServer server,Set<UUID> wanted,int slotBudget,int depthBudget,Map<Location,Set<UUID>> known,List<ItemEntity> carriers,BooleanSupplier carrierTopology){
        if(slotBudget<1||depthBudget<0)throw new IllegalArgumentException("定位预算无效");
        var builder=new Builder(Set.copyOf(wanted),slotBudget,depthBudget);
        var players=List.copyOf(server.getPlayerList().getPlayers());
        var topology=new ArrayList<BooleanSupplier>();
        topology.add(carrierTopology);
        for(var item:carriers){
            BooleanSupplier loaded=()->!item.isRemoved()&&item.level() instanceof ServerLevel level&&level.getServer()==server&&level.getEntity(item.getId())==item;
            builder.root(new Root(new Address(item,0),item::getItem,loaded,
                    ()->item.getEntityData().set(com.reality.neoforge.mixin.ItemEntityDataAccessor.reality$itemData(),item.getItem(),true),()->position(item)));
        }
        for(var player:players){
            BooleanSupplier online=()->server.getPlayerList().getPlayer(player.getUUID())==player;
            var inventory=player.getInventory();builder.container(inventory,online,()->position(player));
            builder.container(player.getEnderChestInventory(),online,()->null);
            var menu=player.containerMenu;BooleanSupplier menuActive=()->online.getAsBoolean()&&player.containerMenu==menu&&menu.stillValid(player);
            builder.root(new Root(new Address(menu,-1),menu::getCarried,menuActive,menu::broadcastChanges,()->position(player)));
            if(!menu.getClass().getName().startsWith("net.minecraft.")){builder.notes.add("第三方或私有菜单尚无事务定位适配");continue;}
            // Read each supported physical inventory, not only the menu's exposed slots.
            for(var container:menuContainers(menu))builder.related(container);
            for(var slot:menu.slots){
                var container=slot.container;if(container==inventory||container==player.getEnderChestInventory())continue;
                if(container instanceof ResultContainer)continue;
                if(!container.getClass().getName().startsWith("net.minecraft.")){builder.notes.add("私有库存尚无事务定位适配");continue;}
                int index=slot.getContainerSlot();if(index<0||index>=container.getContainerSize()){builder.complete=false;builder.notes.add("菜单槽地址无效");continue;}
                builder.slot(container,index,menuActive,()->container instanceof BlockEntity block?position(block):container instanceof Entity entity?position(entity):null);
            }
        }
        for(var entry:known.entrySet()){
            var location=entry.getKey();
            if(location.entity()!=null){
                // UUID map lookups in loaded levels only: neither nearby scans nor forced loads.
                var found=loadedEntities(server,location.entity().id());topology.add(()->found.equals(loadedEntities(server,location.entity().id())));
                if(found.size()!=1||!(found.getFirst() instanceof Container container)||!entityAvailable(container)||!location.entity().equals(location(found.getFirst()).entity())){
                    builder.unavailable.addAll(entry.getValue());builder.notes.add("已记录的移动容器尚未加载或身份不唯一，相关原件保留等待");continue;
                }
                builder.entity(container);if(!location.equals(location(found.getFirst())))builder.observations.put(location,Set.of());continue;
            }
            var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(location.dimension())));var pos=BlockPos.of(location.position());
            if(level==null||!level.hasChunkAt(pos)){
                builder.unavailable.addAll(entry.getValue());builder.notes.add("已记录的原版容器尚未加载，相关原件保留等待");
                topology.add(()->level==null?server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(location.dimension())))==null:!level.hasChunkAt(pos));continue;
            }
            var block=level.getBlockEntity(pos);
            topology.add(()->level.hasChunkAt(pos)&&level.getBlockEntity(pos)==block);
            if(block instanceof Container container&&location.equals(location(block))&&blockAvailable(container))builder.block(container);
            else builder.observations.put(location,Set.of()); // Observably gone/replaced is not item destruction.
        }
        return builder.finish(()->players.equals(server.getPlayerList().getPlayers())&&topology.stream().allMatch(BooleanSupplier::getAsBoolean));
    }
    /** Close events keep the old menu object after player.containerMenu changes. No opening or chunk loads. */
    public static Scan observeMenu(AbstractContainerMenu menu,Set<UUID> wanted){
        var builder=new Builder(Set.copyOf(wanted),MAX_SCANNED_SLOTS,MAX_NESTING);
        for(var container:menuContainers(menu))builder.related(container);
        return builder.finish(()->true);
    }
    /** A successful native move already touched these inventories. Observe only its two
     * endpoints, never neighboring inventories or a chunk-wide list. Hints are not leases. */
    public static Scan observeTransfer(Container source,Container destination,Set<UUID> wanted){
        var builder=new Builder(Set.copyOf(wanted),MAX_SCANNED_SLOTS,MAX_NESTING);
        builder.related(source);builder.related(destination);
        return builder.finish(()->true);
    }
    /** Destruction retires a container hint, not its items. Native drops may still hold the
     * original. Unload and dimension-transfer removals are deliberately not observations. */
    public static Scan observeRemoval(Entity entity){
        var builder=new Builder(Set.of(),MAX_SCANNED_SLOTS,MAX_NESTING);var address=location(entity);var reason=entity.getRemovalReason();
        if(address!=null&&entity.isRemoved()&&reason!=null&&reason.shouldDestroy())builder.observations.put(address,Set.of());
        return builder.finish(()->entity.isRemoved());
    }
    public static Container loadedContainer(net.minecraft.world.level.Level level,BlockPos pos){
        if(level==null||level.isClientSide()||!level.hasChunkAt(pos))return null;
        var block=level.getBlockEntity(pos);
        if(!(block instanceof Container container)||location(block)==null||!blockAvailable(container))return null;
        var state=block.getBlockState();
        if(state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock chest){
            if(state.getValue(net.minecraft.world.level.block.ChestBlock.TYPE)!=net.minecraft.world.level.block.state.properties.ChestType.SINGLE
                    &&!level.hasChunkAt(pos.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(state))))return null;
            return net.minecraft.world.level.block.ChestBlock.getContainer(chest,state,level,pos,true);
        }
        return container;
    }
    /** Cheap ordinary-item path; nested immutable containers have the same bounded walk as
     * the writable locator. An incomplete probe must request a full, fail-closed observation. */
    public static boolean mayContain(ItemStack stack,Set<UUID> wanted){
        if(wanted.isEmpty()||stack.isEmpty())return false;
        var id=identity(stack);if(id!=null&&wanted.contains(id))return true;
        return hasContents(stack)&&nestedMayContain(stack,wanted,new int[]{0},0);
    }
    private static boolean hasContents(ItemStack stack){return Contents.CONTAINER.size(stack)>0||Contents.BUNDLE.size(stack)>0;}
    private static boolean nestedMayContain(ItemStack stack,Set<UUID> wanted,int[] visited,int depth){
        if(++visited[0]>MAX_SCANNED_SLOTS)return true;
        if(stack.isEmpty())return false;
        var id=identity(stack);if(id!=null&&wanted.contains(id))return true;
        if(!hasContents(stack))return false;
        if(depth>=MAX_NESTING||stack.getCount()!=1)return true;
        for(var contents:CONTENTS)for(int slot=0;slot<contents.size(stack);slot++)if(nestedMayContain(contents.get(stack,slot),wanted,visited,depth+1))return true;
        return false;
    }
    private static Set<Container> menuContainers(AbstractContainerMenu menu){
        var blocks=Collections.newSetFromMap(new IdentityHashMap<Container,Boolean>());
        if(!menu.getClass().getName().startsWith("net.minecraft."))return blocks;
        for(var slot:menu.slots){var address=CompoundSlots.unwrap(slot.container,slot.getContainerSlot());
            if(address!=null&&address.container() instanceof Container container&&(container instanceof BlockEntity block&&location(block)!=null&&blockAvailable(container)||entityAvailable(container)))blocks.add(container);
        }
        return blocks;
    }
    private static Location location(BlockEntity block){
        if(block.getLevel()==null||!block.getClass().getName().startsWith("net.minecraft."))return null;
        var type=BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(block.getType());if(type==null||!type.getNamespace().equals("minecraft"))return null;
        return new Location(block.getLevel().dimension().location().toString(),block.getBlockPos().asLong(),type.toString());
    }
    private static Location location(Entity entity){
        if(!(entity instanceof Container)||!entity.getClass().getName().startsWith("net.minecraft.")||!(entity.getType()==EntityType.CHEST_MINECART||entity.getType()==EntityType.HOPPER_MINECART||entity.getType()==EntityType.CHEST_BOAT))return null;
        return new Location(entity.level().dimension().location().toString(),entity.getUUID(),BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
    }
    private static List<Entity> loadedEntities(MinecraftServer server,UUID id){var result=new ArrayList<Entity>();for(var level:server.getAllLevels()){var entity=level.getEntity(id);if(entity!=null&&!entity.isRemoved())result.add(entity);}return List.copyOf(result);}
    private static boolean entityAvailable(Container container){return container instanceof Entity entity&&location(entity)!=null&&!entity.isRemoved()&&entity.level() instanceof ServerLevel level&&level.hasChunkAt(entity.blockPosition())&&level.getEntity(entity.getUUID())==entity;}
    private static CanvasRegion.Position position(Entity entity){return new CanvasRegion.Position(entity.getX(),entity.getY(),entity.getZ(),entity.level().dimension().location().toString());}
    private static CanvasRegion.Position position(ServerPlayer player){return new CanvasRegion.Position(player.getX(),player.getY(),player.getZ(),player.level().dimension().location().toString());}
    private static CanvasRegion.Position position(BlockEntity block){if(block.getLevel()==null)return null;var center=block.getBlockPos().getCenter();return new CanvasRegion.Position(center.x,center.y,center.z,block.getLevel().dimension().location().toString());}
    private static UUID identity(ItemStack stack){var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();return tag.hasUUID("reality:holder_id")?tag.getUUID("reality:holder_id"):null;}
    private static boolean blockAvailable(Container container){
        if(container instanceof Entity)return entityAvailable(container);
        if(!(container instanceof BlockEntity block))return true;
        var level=block.getLevel();return level!=null&&!block.isRemoved()&&level.hasChunkAt(block.getBlockPos())&&level.getBlockEntity(block.getBlockPos())==block;
    }
    /** This version adapter reads only two known vanilla fields. Never infer a storage address
     * from ItemStack object identity: two physical slots can erroneously contain the same object. */
    private static final class CompoundSlots {
        static final java.lang.reflect.Field FIRST=field("container1"),SECOND=field("container2");
        private static java.lang.reflect.Field field(String name){try{var f=CompoundContainer.class.getDeclaredField(name);return f.trySetAccessible()?f:null;}catch(ReflectiveOperationException|SecurityException ignored){return null;}}
        static Address unwrap(Container container,int index){
            try{for(int depth=0;container instanceof CompoundContainer;depth++){
                if(depth>=MAX_NESTING||FIRST==null||SECOND==null)return null;
                var first=(Container)FIRST.get(container);var second=(Container)SECOND.get(container);int firstSize=first.getContainerSize();
                if(index<firstSize)container=first;else{container=second;index-=firstSize;}
            }return index>=0&&index<container.getContainerSize()?new Address(container,index):null;}catch(ReflectiveOperationException|ClassCastException ignored){return null;}
        }
    }
    private static final class Builder {
        final Set<UUID> wanted;final int budget,depth;final Map<Address,Root> roots=new LinkedHashMap<>();final Map<UUID,List<Match>> matches=new HashMap<>();
        final Map<Location,Set<UUID>> observations=new LinkedHashMap<>();final Set<UUID> unavailable=new HashSet<>();int failures;
        final Set<String> notes=new LinkedHashSet<>();boolean complete=true;int visited;
        Builder(Set<UUID> wanted,int budget,int depth){this.wanted=wanted;this.budget=budget;this.depth=depth;}
        void related(Container container){
            if(container==null)return;
            if(container instanceof CompoundContainer){
                int size=container.getContainerSize();
                if(size>budget){complete=false;notes.add("搬运容器地址预算未完成");return;}
                for(int slot=0;slot<size;slot++){
                    var address=CompoundSlots.unwrap(container,slot);
                    if(address==null){complete=false;notes.add("搬运双箱地址不可确认");return;}
                    related((Container)address.container());
                }
            }else if(container instanceof BlockEntity block&&location(block)!=null&&blockAvailable(container))block(container);
            else if(entityAvailable(container))entity(container);
        }
        void block(Container container){
            var block=(BlockEntity)container;var address=location(block);if(address==null||observations.containsKey(address))return;
            if(!blockAvailable(container))return;
            container(container,()->blockAvailable(container),()->position(block));
            var ids=new HashSet<UUID>();for(int slot=0;slot<container.getContainerSize();slot++){
                var root=roots.get(new Address(container,slot));if(root==null||!root.scanned)return;ids.addAll(root.identities);
            }
            observations.put(address,Set.copyOf(ids));
        }
        void entity(Container container){
            if(!entityAvailable(container))return;var entity=(Entity)container;var address=location(entity);if(observations.containsKey(address))return;
            container(container,()->entityAvailable(container),()->position(entity));
            var ids=new HashSet<UUID>();for(int slot=0;slot<container.getContainerSize();slot++){var root=roots.get(new Address(container,slot));if(root==null||!root.scanned)return;ids.addAll(root.identities);}observations.put(address,Set.copyOf(ids));
        }
        void container(Container container,BooleanSupplier live,Supplier<CanvasRegion.Position> position){for(int slot=0;slot<container.getContainerSize();slot++)slot(container,slot,live,position);}
        void slot(Container container,int index,BooleanSupplier live,Supplier<CanvasRegion.Position> position){
            if(container instanceof CompoundContainer){
                var address=CompoundSlots.unwrap(container,index);
                if(address==null){complete=false;notes.add("双箱实际槽位不可确认，不能认定唯一来源");return;}
                var actual=(Container)address.container();
                if(!actual.getClass().getName().startsWith("net.minecraft.")){notes.add("双箱包含尚无事务适配的私有库存");return;}
                slot(actual,address.slot(),live,()->actual instanceof BlockEntity block?position(block):actual instanceof Entity entity?position(entity):null);return;
            }
            if(roots.containsKey(new Address(container,index)))return;
            if(visited>=budget){complete=false;notes.add("原物品定位槽位预算未完成，不能认定唯一来源");return;}
            root(new Root(new Address(container,index),()->container.getItem(index),()->live.getAsBoolean()&&blockAvailable(container),container::setChanged,position));
        }
        void root(Root root){
            if(roots.containsKey(root.address))return;
            if(visited>=budget){complete=false;notes.add("原物品定位槽位预算未完成，不能认定唯一来源");return;}
            roots.put(root.address,root);int before=failures;walk(root,root.actual,List.of(),0);root.scanned=failures==before;
        }
        void walk(Root root,ItemStack value,List<NestedSlot> path,int nesting){
            if(++visited>budget){failures++;complete=false;notes.add("原物品定位槽位预算未完成，不能认定唯一来源");return;}
            if(value.isEmpty())return;var id=identity(value);if(id!=null&&wanted.contains(id)){matches.computeIfAbsent(id,ignored->new ArrayList<>()).add(new Match(root,path));root.identities.add(id);}
            if(!hasContents(value))return;
            if(value.getCount()!=1){failures++;complete=false;notes.add("叠加容器物品无法证明内部原件的数量");return;}
            if(nesting>=depth){failures++;complete=false;notes.add("原物品定位嵌套深度未完成，不能认定唯一来源");return;}
            for(var contents:CONTENTS)for(int i=0;i<contents.size(value);i++){
                if(visited>=budget){failures++;complete=false;notes.add("原物品定位槽位预算未完成，不能认定唯一来源");return;}
                var nested=new ArrayList<>(path);nested.add(new NestedSlot(contents,i));walk(root,contents.get(value,i),List.copyOf(nested),nesting+1);
            }
        }
        Scan finish(BooleanSupplier topology){return new Scan(new ArrayList<>(roots.values()),matches,complete,String.join("；",notes),visited,topology,unavailable,observations);}
    }
    public static final class SourceLease {
        private final Root root;private final List<NestedSlot> path;private final UUID identity;
        private final ItemStack before,working;private ItemStack after;private boolean applied;
        private SourceLease(Root root,List<NestedSlot> path,UUID identity){
            this.root=root;this.path=path;this.identity=identity;before=root.actual.copy();working=leaf(before,path).copy();
            if(!identity.equals(DeferredItemSources.identity(working)))throw new IllegalStateException("定位后的原物品已移动");
        }
        public ItemStack working(){return working;}
        /** Only a direct, genuinely live stack can prove recovery from an earlier UUID collision. */
        public ItemStack evidence(){return path.isEmpty()?root.actual:null;}
        public CanvasRegion.Position position(){return root.position.get();}
        public UUID identity(){return identity;}
        public boolean sameSource(SourceLease other){return root.address.equals(other.root.address)&&path.equals(other.path)&&ItemStack.matches(before,other.before);}
        public void validate(){
            if(!root.available.getAsBoolean()||root.read.get()!=root.actual||!ItemStack.matches(root.actual,before))throw new IllegalStateException("延迟物品所在槽位或内容已变化，未覆盖新物品");
        }
        public void commit(){
            validate();if(!identity.equals(DeferredItemSources.identity(working)))throw new IllegalStateException("延迟工作副本身份已变化");
            var expected=leaf(before,path).copy();var custom=working.get(DataComponents.CUSTOM_DATA);
            if(custom==null)expected.remove(DataComponents.CUSTOM_DATA);else expected.set(DataComponents.CUSTOM_DATA,custom);
            if(!ItemStack.matches(expected,working))throw new IllegalStateException("延迟数值事务不能改写物品类型、数量或非数值组件");
            var next=rebuild(before,path,0,working);if(ItemStack.matches(before,next))return;
            apply(next);applied=true;after=root.actual.copy();root.changed.run();assertAfter();
        }
        public void rollback(){if(!applied)return;assertAfter();apply(before);applied=false;root.changed.run();if(!ItemStack.matches(root.actual,before))throw new IllegalStateException("延迟物品回滚未确认，保留结算诊断");root.baseline=root.actual.copy();}
        private void apply(ItemStack state){
            // Numerical effects only change the leaf CUSTOM_DATA; nested writeback changes only
            // the first immutable storage component. Preserve the root's Java identity and
            // any other storage component it may have.
            if(path.isEmpty()){var data=state.get(DataComponents.CUSTOM_DATA);if(data==null)root.actual.remove(DataComponents.CUSTOM_DATA);else root.actual.set(DataComponents.CUSTOM_DATA,data);}
            else path.getFirst().contents().copyComponent(state,root.actual);
        }
        private void assertAfter(){if(!root.available.getAsBoolean()||root.read.get()!=root.actual||!ItemStack.matches(root.actual,after))throw new IllegalStateException("延迟物品写回后槽位再次变化，禁止覆盖或盲目重放");}
        private static ItemStack leaf(ItemStack root,List<NestedSlot> path){var result=root;for(var slot:path)result=slot.contents().get(result,slot.index());return result;}
        private static ItemStack rebuild(ItemStack value,List<NestedSlot> path,int depth,ItemStack replacement){
            if(depth==path.size())return replacement.copy();var result=value.copy();var slot=path.get(depth);var contents=slot.contents();
            contents.get(value,slot.index()); // Validate before rebuilding, without mutating a component child.
            var items=new ArrayList<ItemStack>();for(int i=0;i<contents.size(value);i++)items.add(contents.get(value,i));
            items.set(slot.index(),rebuild(items.get(slot.index()),path,depth+1,replacement));contents.replace(result,items);return result;
        }
    }
    private DeferredItemSources(){}
}

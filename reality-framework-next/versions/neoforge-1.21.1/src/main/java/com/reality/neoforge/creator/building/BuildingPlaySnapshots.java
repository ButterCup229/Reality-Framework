package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import java.util.*;
import java.util.function.Function;

/** Server-thread native baselines for explicit test resets. Functional data stays
 * coordinate-owned, not per viewer. Players, their inventories and arbitrary AI
 * entities are never captured. Legacy worlds acquire a baseline on first observation;
 * an author must finish editing before a new baseline can be captured. */
final class BuildingPlaySnapshots extends SavedData {
    private static final Factory<BuildingPlaySnapshots> FACTORY=new Factory<>(BuildingPlaySnapshots::new,BuildingPlaySnapshots::load);
    private static final class Card {
        final Map<Long,Column> columns=new LinkedHashMap<>();
        final ArrayDeque<Long> pending=new ArrayDeque<>();
        String error="";
    }
    private record Column(BuildingScene.Box box,Map<BlockPos,CompoundTag> blocks,Map<UUID,CompoundTag> entities){}
    private final Map<String,Card> cards=new LinkedHashMap<>();
    private final ArrayDeque<String> ready=new ArrayDeque<>();
    static BuildingPlaySnapshots of(ServerLevel level){return level.getDataStorage().computeIfAbsent(FACTORY,"reality_building_play_baselines");}
    private static String key(String scene,String card){UUID.fromString(scene);if(!card.equals("base"))UUID.fromString(card);return scene+":"+card;}
    void authoring(String scene,String card){if(cards.remove(key(scene,card))!=null)setDirty();}
    void forget(String scene){UUID.fromString(scene);if(cards.keySet().removeIf(k->k.startsWith(scene+":")))setDirty();}
    void cancel(String scene){for(var row:cards.entrySet())if(row.getKey().startsWith(scene+":")){row.getValue().pending.clear();row.getValue().error="";}setDirty();}
    boolean pending(String scene){return cards.entrySet().stream().anyMatch(e->e.getKey().startsWith(scene+":")&&!e.getValue().pending.isEmpty());}
    boolean pending(String scene,long column){return cards.entrySet().stream().anyMatch(e->e.getKey().startsWith(scene+":")&&e.getValue().pending.contains(column));}
    String error(String scene){return cards.entrySet().stream().filter(e->e.getKey().startsWith(scene+":")).map(e->e.getValue().error).filter(e->!e.isEmpty()).findFirst().orElse("");}
    void capture(ServerLevel level,BuildingScene.Recording baseline,String card,long packed){
        var config=baseline.config();if(!config.dimension().equals(level.dimension().location().toString()))return;
        var chunkPos=new ChunkPos(packed);var chunk=level.getChunkSource().getChunkNow(chunkPos.x,chunkPos.z);if(chunk==null)return;
        var box=config.boxFor(card);if(!intersects(box,chunkPos))return;
        var entry=cards.computeIfAbsent(key(config.id(),card),k->new Card());if(entry.columns.containsKey(packed))return;
        var blocks=new LinkedHashMap<BlockPos,CompoundTag>();var entities=new LinkedHashMap<UUID,CompoundTag>();var lookup=baseline.cardLookup(card);
        for(var row:new ArrayList<>(chunk.getBlockEntities().entrySet())){
            if(config.isolatedInventory(card))continue;
            var pos=row.getKey();var cell=lookup.apply(point(pos));if(cell==null)continue;
            var state=BuildingSceneService.parse(level,cell.block());if(state.getBlock()!=row.getValue().getBlockState().getBlock())continue;
            blocks.put(pos.immutable(),row.getValue().saveWithFullMetadata(level.registryAccess()));
        }
        for(var entity:level.getEntitiesOfClass(HangingEntity.class,bounds(box,chunkPos),BuildingPlaySnapshots::supported)){
            if(!owns(lookup,box,chunkPos,entity))continue;
            var tag=new CompoundTag();if(entity.save(tag)){validateEntityTag(tag,box,chunkPos);entities.put(entity.getUUID(),tag);}
        }
        entry.columns.put(packed,new Column(box,blocks,entities));setDirty();
    }
    void request(String scene,String card){String name=key(scene,card);var entry=cards.get(name);if(entry==null)return;entry.pending.clear();entry.pending.addAll(entry.columns.keySet());entry.error="";ready.remove(name);if(!entry.pending.isEmpty())ready.addLast(name);setDirty();}
    /** Inspect at most 32 pending columns; restore at most one loaded column. A
     * failed column remains pending without log/tick retry storms until requested again. */
    void tick(ServerLevel level,Function<String,BuildingScene.Recording> active){
        for(int inspected=0;inspected<32&&!ready.isEmpty();inspected++){
            String name=ready.removeFirst();var entry=cards.get(name);
            if(entry==null||entry.pending.isEmpty()||!entry.error.isEmpty())continue;
            String[] identity=name.split(":",-1);var baseline=active.apply(identity[0]);
            if(baseline==null){ready.addLast(name);continue;}
            long packed=entry.pending.removeFirst();var pos=new ChunkPos(packed);
            // Rotate cards as well as columns: an unloaded large card must not
            // starve a second player's already-loaded reset indefinitely.
            if(level.getChunkSource().getChunkNow(pos.x,pos.z)==null){entry.pending.addLast(packed);ready.addLast(name);continue;}
            try{restore(level,pos,entry.columns.get(packed),baseline,identity[1]);setDirty();if(!entry.pending.isEmpty())ready.addLast(name);}
            catch(RuntimeException failure){entry.pending.addFirst(packed);entry.error=Objects.toString(failure.getMessage(),failure.getClass().getSimpleName());setDirty();com.reality.neoforge.RealityMod.LOGGER.error("Building native reset paused; baseline and pending column retained: {}",pos,failure);}
            return;
        }
    }
    private static void restore(ServerLevel level,ChunkPos chunk,Column column,BuildingScene.Recording baseline,String card){
        if(!column.box.equals(baseline.config().boxFor(card)))throw new IllegalStateException("建筑范围已改变，拒绝使用旧恢复快照");
        var lookup=baseline.cardLookup(card);var before=new LinkedHashMap<BlockPos,CompoundTag>();
        var blocks=baseline.config().isolatedInventory(card)?Map.<BlockPos,CompoundTag>of():column.blocks;
        // Validate every target and detached replacement before any live data changes.
        for(var row:blocks.entrySet()){
            var cell=lookup.apply(point(row.getKey()));var entity=level.getBlockEntity(row.getKey());
            if(cell==null||entity==null||BuildingSceneService.parse(level,cell.block()).getBlock()!=entity.getBlockState().getBlock())throw new IllegalStateException("恢复目标功能方块不存在或已改变："+row.getKey().toShortString());
            var current=entity.saveWithFullMetadata(level.registryAccess());
            if(!current.getString("id").equals(row.getValue().getString("id")))throw new IllegalStateException("恢复目标功能类型已改变："+row.getKey().toShortString());
            if(BlockEntity.loadStatic(row.getKey(),entity.getBlockState(),row.getValue().copy(),level.registryAccess())==null)throw new IllegalStateException("无效的功能方块恢复数据");
            before.put(row.getKey(),current);
        }
        var wanted=new LinkedHashMap<UUID,Entity>();var existing=new LinkedHashMap<UUID,HangingEntity>();
        var entityBefore=new LinkedHashMap<UUID,CompoundTag>();
        for(var entity:level.getEntitiesOfClass(HangingEntity.class,bounds(column.box,chunk),BuildingPlaySnapshots::supported)){
            if(!owns(lookup,column.box,chunk,entity))continue;
            var tag=new CompoundTag();if(!entity.save(tag))throw new IllegalStateException("无法备份当前建筑装饰实体");existing.put(entity.getUUID(),entity);entityBefore.put(entity.getUUID(),tag);
        }
        for(var row:column.entities.entrySet()){
            validateEntityTag(row.getValue(),column.box,chunk);
            for(var dimension:level.getServer().getAllLevels()){
                var conflict=dimension.getEntity(row.getKey());
                if(conflict!=null&&(dimension!=level||conflict!=existing.get(row.getKey())))throw new IllegalStateException("恢复实体身份已被其他位置使用");
            }
            var decoded=EntityType.loadEntityRecursive(row.getValue().copy(),level,e->e);
            if(!(decoded instanceof HangingEntity hanging)||!supported(hanging)||!owns(lookup,column.box,chunk,hanging)||!row.getKey().equals(decoded.getUUID()))throw new IllegalStateException("无效的建筑装饰实体快照");
            var old=existing.get(row.getKey());if(old!=null&&old.getType()!=decoded.getType())throw new IllegalStateException("恢复实体类型已改变");wanted.put(row.getKey(),decoded);
        }
        // Closing a menu may transfer its cursor into the player's inventory. Refuse
        // instead: the user closes affected menus normally, and explicitly retries.
        BuildingSceneService.requireRestoreMenusClosed(level,before.keySet());
        var changedBlocks=new ArrayList<BlockPos>();var changedEntities=new ArrayList<UUID>();var added=new ArrayList<Entity>();var removed=new ArrayList<UUID>();
        try{
            for(var row:blocks.entrySet()){
                changedBlocks.add(row.getKey());loadBlock(level,row.getKey(),row.getValue());
            }
            for(var row:wanted.entrySet()){
                var old=existing.get(row.getKey());
                if(old!=null){changedEntities.add(row.getKey());old.load(column.entities.get(row.getKey()).copy());}
                else{added.add(row.getValue());if(!level.addFreshEntity(row.getValue()))throw new IllegalStateException("建筑装饰实体无法恢复");}
            }
            // No loot callbacks: resetting the map must not manufacture dropped copies.
            for(var row:existing.entrySet())if(!wanted.containsKey(row.getKey())){removed.add(row.getKey());row.getValue().discard();}
            if(baseline.config().isolatedInventory(card))BuildingCardInventories.of(level).restoreColumn(level,baseline.config().id(),card,chunk.toLong());
        }catch(RuntimeException failure){
            for(var entity:added)try{entity.discard();}catch(RuntimeException rollback){failure.addSuppressed(rollback);}
            Collections.reverse(changedEntities);for(var id:changedEntities)try{existing.get(id).load(entityBefore.get(id).copy());}catch(RuntimeException rollback){failure.addSuppressed(rollback);}
            for(var id:removed)try{if(level.getEntity(id)==null){var entity=EntityType.loadEntityRecursive(entityBefore.get(id).copy(),level,e->e);if(entity==null||!level.addFreshEntity(entity))throw new IllegalStateException("装饰实体回滚失败");}}catch(RuntimeException rollback){failure.addSuppressed(rollback);}
            Collections.reverse(changedBlocks);for(var pos:changedBlocks)try{loadBlock(level,pos,before.get(pos));}catch(RuntimeException rollback){failure.addSuppressed(rollback);}
            throw failure;
        }
    }
    private static void loadBlock(ServerLevel level,BlockPos pos,CompoundTag tag){var entity=Objects.requireNonNull(level.getBlockEntity(pos));entity.loadWithComponents(tag.copy(),level.registryAccess());entity.setChanged();level.sendBlockUpdated(pos,entity.getBlockState(),entity.getBlockState(),2);}
    private static boolean supported(HangingEntity entity){return entity instanceof ItemFrame||entity instanceof Painting;}
    private static BuildingScene.Pos point(BlockPos pos){return new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());}
    private static boolean owns(Function<BuildingScene.Pos,BuildingScene.Cell> lookup,BuildingScene.Box box,ChunkPos chunk,HangingEntity entity){return new ChunkPos(entity.getPos()).equals(chunk)&&box.contains(point(entity.getPos()))&&lookup.apply(point(entity.getPos()))!=null;}
    private static boolean intersects(BuildingScene.Box box,ChunkPos chunk){return chunk.getMaxBlockX()>=box.min().x()&&chunk.getMinBlockX()<=box.max().x()&&chunk.getMaxBlockZ()>=box.min().z()&&chunk.getMinBlockZ()<=box.max().z();}
    private static AABB bounds(BuildingScene.Box box,ChunkPos chunk){return new AABB(Math.max(box.min().x(),chunk.getMinBlockX()),box.min().y(),Math.max(box.min().z(),chunk.getMinBlockZ()),Math.min((double)box.max().x()+1,chunk.getMaxBlockX()+1D),box.max().y()+1D,Math.min((double)box.max().z()+1,chunk.getMaxBlockZ()+1D)).inflate(1);}
    private static void validateEntityTag(CompoundTag tag,BuildingScene.Box box,ChunkPos chunk){
        String type=tag.getString("id");if(!Set.of("minecraft:item_frame","minecraft:glow_item_frame","minecraft:painting").contains(type)||!tag.hasUUID("UUID")||tag.contains("Passengers"))throw new IllegalArgumentException("无效的建筑装饰实体类型");
        var anchor=new BlockPos(tag.getInt("TileX"),tag.getInt("TileY"),tag.getInt("TileZ"));
        if(!tag.contains("TileX",Tag.TAG_INT)||!tag.contains("TileY",Tag.TAG_INT)||!tag.contains("TileZ",Tag.TAG_INT)||!box.contains(point(anchor))||!new ChunkPos(anchor).equals(chunk))throw new IllegalArgumentException("建筑装饰实体快照超出列范围");
    }
    static BuildingPlaySnapshots load(CompoundTag tag,HolderLookup.Provider lookup){
        var result=new BuildingPlaySnapshots();
        for(var element:tag.getList("cards",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)element;String name=row.getString("key");var split=name.split(":",-1);if(split.length!=2)throw new IllegalArgumentException("Invalid building native snapshot identity");key(split[0],split[1]);var card=new Card();
            for(var value:row.getList("columns",Tag.TAG_COMPOUND)){
                var c=(CompoundTag)value;var min=BlockPos.of(c.getLong("min"));var max=BlockPos.of(c.getLong("max"));var box=new BuildingScene.Box(point(min),point(max));long packed=c.getLong("pos");var chunk=new ChunkPos(packed);
                if(!intersects(box,chunk))throw new IllegalArgumentException("Native snapshot column outside card");
                var blocks=new LinkedHashMap<BlockPos,CompoundTag>();
                for(var b:c.getList("blocks",Tag.TAG_COMPOUND)){var n=(CompoundTag)b;var pos=new BlockPos(n.getInt("x"),n.getInt("y"),n.getInt("z"));if(!box.contains(point(pos))||!new ChunkPos(pos).equals(chunk)||n.getString("id").isEmpty()||blocks.put(pos,n.copy())!=null)throw new IllegalArgumentException("Invalid native block snapshot");}
                var entities=new LinkedHashMap<UUID,CompoundTag>();for(var e:c.getList("entities",Tag.TAG_COMPOUND)){var n=(CompoundTag)e;validateEntityTag(n,box,chunk);if(entities.put(n.getUUID("UUID"),n.copy())!=null)throw new IllegalArgumentException("Duplicate native entity snapshot");}
                if(card.columns.put(packed,new Column(box,blocks,entities))!=null)throw new IllegalArgumentException("Duplicate native snapshot column");if(c.getBoolean("pending"))card.pending.add(packed);
            }
            if(result.cards.put(name,card)!=null)throw new IllegalArgumentException("Duplicate native snapshot card");if(!card.pending.isEmpty())result.ready.addLast(name);
        }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup){
        var saved=new ListTag();
        for(var row:cards.entrySet()){
            var entry=new CompoundTag();entry.putString("key",row.getKey());var columns=new ListTag();var pending=new HashSet<>(row.getValue().pending);
            for(var col:row.getValue().columns.entrySet()){
                var value=new CompoundTag();value.putLong("pos",col.getKey());value.putBoolean("pending",pending.contains(col.getKey()));var data=col.getValue();
                value.putLong("min",new BlockPos(data.box.min().x(),data.box.min().y(),data.box.min().z()).asLong());value.putLong("max",new BlockPos(data.box.max().x(),data.box.max().y(),data.box.max().z()).asLong());
                var blocks=new ListTag();data.blocks.values().forEach(n->blocks.add(n.copy()));value.put("blocks",blocks);var entities=new ListTag();data.entities.values().forEach(n->entities.add(n.copy()));value.put("entities",entities);columns.add(value);
            }
            entry.put("columns",columns);saved.add(entry);
        }
        tag.put("cards",saved);return tag;
    }
}

package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.mixin.BuildingBlockItemAccess;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import java.util.*;

/**
 * Synchronous structural transaction. Native placement/companion callbacks see the selected
 * card and write only this overlay. No chunks, containers, drops or scheduled world ticks are
 * changed during preparation. Commit validates every cell together, including companion cells.
 */
public final class BuildingPlacement {
    private static final ThreadLocal<BuildingPlacement> ACTIVE = new ThreadLocal<>();
    private final ServerPlayer player;
    private final Map<BlockPos,BlockState> changes = new LinkedHashMap<>();
    private final Map<BlockPos,BlockEntity> entities = new HashMap<>();
    private final Map<BlockPos,ResolvableProfile> headProfiles = new LinkedHashMap<>();
    private final ArrayDeque<BlockPos> shapes = new ArrayDeque<>();
    private final List<net.minecraft.world.entity.Entity> spawned = new ArrayList<>();
    private final Map<BlockPos,net.neoforged.neoforge.common.util.BlockSnapshot> placementSnapshots=new LinkedHashMap<>();
    private Direction placementFace;
    private final boolean gameplay;
    private int work;
    private BuildingPlacement(ServerPlayer player){this.player=player;this.gameplay=!BuildingSceneService.externalRecording(player);}
    public static boolean active(Level level){var tx=ACTIVE.get();return tx!=null&&tx.player.level()==level;}
    public static boolean active(){return ACTIVE.get()!=null;}
    /** A shared block may return PASS after the interaction event, allowing vanilla
     * to try the held block item. That fallback must use the same card transaction. */
    public static InteractionResult useOn(UseOnContext context){
        if(!(context.getPlayer() instanceof ServerPlayer player)
                ||!(context.getItemInHand().getItem() instanceof BlockItem item)||active())return null;
        var clicked=context.getClickedPos();
        var adjacent=clicked.relative(context.getClickedFace());
        boolean recording=BuildingSceneService.recording(player,clicked)!=null
                ||BuildingSceneService.recording(player,adjacent)!=null;
        boolean gameplay=BuildingSceneService.playEditable(player,clicked)||BuildingSceneService.playEditable(player,adjacent);
        if(!recording&&!gameplay){
            return BuildingSceneService.managed(player,clicked)||BuildingSceneService.managed(player,adjacent)
                    ?InteractionResult.FAIL:null;
        }
        // NeoForge's item-use route can reach this hook without ItemStack's
        // vanilla adventure guard. Evaluate CanPlaceOn against the visible block.
        if(gameplay&&!player.getAbilities().mayBuild&&!BuildingSceneService.reading(player,()->
                context.getItemInHand().canPlaceOnBlockInAdventureMode(new net.minecraft.world.level.block.state.pattern.BlockInWorld(player.level(),clicked,false))))return InteractionResult.PASS;
        if(!com.reality.neoforge.creator.player.PlayerActions.canUse(player,context.getItemInHand())
                ||!com.reality.neoforge.creator.player.PlayerActions.canPlace(player,item.getBlock()))return InteractionResult.FAIL;
        var hit=new BlockHitResult(context.getClickLocation(),context.getClickedFace(),clicked,context.isInside());
        if(gameplay)return BuildingSceneService.reading(player,()->com.reality.neoforge.event.PlacementTransactions.use(context,
                ()->commitUse(player,context,hit,true)));
        return commitUse(player,context,hit,false);
    }
    private static InteractionResult commitUse(ServerPlayer player,UseOnContext context,BlockHitResult hit,boolean gameplay){
        try{
            place(player,context.getHand(),hit);
            if(gameplay&&!player.isCreative())context.getItemInHand().shrink(1);
            return InteractionResult.SUCCESS;
        }catch(Exception error){
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("[建筑录制] "+error.getMessage()),true);
            BuildingSceneService.externalCorrect(player,Set.of(hit.getBlockPos(),hit.getBlockPos().relative(hit.getDirection())));
            return InteractionResult.FAIL;
        }
    }
    public static BlockState read(Level level,BlockPos pos,BlockState fallback){
        var tx=ACTIVE.get();return tx!=null&&tx.player.level()==level?tx.changes.getOrDefault(pos,fallback):fallback;
    }
    public static boolean write(Level level,BlockPos pos,BlockState state){
        var tx=ACTIVE.get();if(tx==null||tx.player.level()!=level)throw new IllegalStateException("No building transaction");
        if(level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos)||!level.hasChunkAt(pos))throw new IllegalArgumentException("关联方块超出世界或已加载范围");
        var previous=level.getBlockState(pos);if(previous==state)return false;
        if(++tx.work>16384)throw new IllegalArgumentException("本次放置的关联更新过多，整批修改未保存");
        pos=pos.immutable();
        // Capture the old projection before its first write. Cancellable native
        // protection events later inspect the staged new projection, not the map.
        if(tx.gameplay&&tx.placementFace!=null&&!tx.placementSnapshots.containsKey(pos))
            tx.placementSnapshots.put(pos,net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(),level,pos));
        tx.changes.put(pos,state);tx.entities.remove(pos);tx.shapes.add(pos);return true;
    }
    /** Never expose a live machine/container to a speculative callback. */
    public static BlockEntity entity(Level level,BlockPos pos){
        var tx=ACTIVE.get();if(tx.entities.containsKey(pos))return tx.entities.get(pos);
        var state=level.getBlockState(pos);
        var detached=state.getBlock() instanceof EntityBlock block?block.newBlockEntity(pos.immutable(),state):null;
        tx.entities.put(pos.immutable(),detached);return detached;
    }
    public static void entity(Level level,BlockPos pos,BlockEntity value){ACTIVE.get().entities.put(pos.immutable(),value);}
    /** Entity spawns from native block callbacks become visible only after the
     * structural commit. Authoring callbacks must not mint gameplay drops. */
    public static boolean deferEntity(Level level,net.minecraft.world.entity.Entity entity){
        var tx=ACTIVE.get();if(tx==null||tx.player.level()!=level)return false;
        if(tx.spawned.size()>=1024)throw new IllegalStateException("建筑操作产生过多实体");
        tx.spawned.add(entity);return true;
    }
    /** Called after vanilla break timing and adventure checks. Its native body
     * sees the player's projection, but cannot change the underlying world. */
    public static boolean destroyNative(ServerPlayer player,BlockPos pos,java.util.function.BooleanSupplier original){
        if(active())return original.getAsBoolean();
        if(!BuildingSceneService.managed(player,pos))return original.getAsBoolean();
        if(!BuildingSceneService.playEditable(player,pos))return false;
        var tool=player.getMainHandItem().copy();boolean[] result={false};
        try{prepare(player,tx->result[0]=original.getAsBoolean());return result[0];}
        catch(Exception failure){player.setItemInHand(InteractionHand.MAIN_HAND,tool);BuildingSceneService.externalCorrect(player,Set.of(pos));player.displayClientMessage(net.minecraft.network.chat.Component.literal("[建筑游玩] "+failure.getMessage()),true);return false;}
    }

    static void place(ServerPlayer player,InteractionHand hand,BlockHitResult hit)throws Exception{
        prepare(player,tx->{
            tx.placementFace=hit.getDirection();
            var stack=player.getItemInHand(hand).copy();var item=(BlockItem)stack.getItem();
            var context=item.updatePlacementContext(new BlockPlaceContext(player,hand,stack,hit));
            if(context==null||!context.canPlace())throw new IllegalArgumentException("此位置不能替换为 "+stack.getItem());
            var access=(BuildingBlockItemAccess)item;var state=access.reality$placementState(context);
            if(state==null)throw new IllegalArgumentException("此位置不满足放置条件："+stack.getItem()+" @ "+context.getClickedPos().toShortString());
            state=stack.getOrDefault(DataComponents.BLOCK_STATE,BlockItemStateProperties.EMPTY).apply(state);
            if(!access.reality$placeBlock(context,state))throw new IllegalArgumentException("方块放置失败");
            // The structural transaction intentionally does not copy arbitrary item/container
            // NBT. Player-head identity is a public placement component, not a block state.
            var profile=stack.get(DataComponents.PROFILE);
            if(profile!=null&&(state.is(Blocks.PLAYER_HEAD)||state.is(Blocks.PLAYER_WALL_HEAD)))
                tx.headProfiles.put(context.getClickedPos().immutable(),profile);
            // Includes beds, double plants, doors, and mod-provided companion structures.
            state.getBlock().setPlacedBy(player.level(),context.getClickedPos(),state,player,stack);
        });
    }
    static void destroy(ServerPlayer player,BlockPos pos)throws Exception{
        prepare(player,tx->{
            var level=player.level();var state=level.getBlockState(pos);
            state.getBlock().playerWillDestroy(level,pos,state,player);
            write(level,pos,Blocks.AIR.defaultBlockState());
        });
    }
    static void explode(ServerPlayer player,List<BlockPos> positions,net.minecraft.world.level.Explosion explosion)throws Exception{
        var drops=new ArrayList<Map.Entry<ItemStack,BlockPos>>();
        prepare(player,tx->{
            for(var pos:positions)player.level().getBlockState(pos).onExplosionHit(player.level(),pos,explosion,
                    (item,at)->drops.add(Map.entry(item.copy(),at.immutable())));
        });
        // Native loot is made visible only after the whole card delta committed.
        for(var drop:drops)Block.popResource(player.level(),drop.getValue(),drop.getKey());
    }
    private static void prepare(ServerPlayer player,java.util.function.Consumer<BuildingPlacement> action)throws Exception{
        if(ACTIVE.get()!=null)throw new IllegalStateException("不能嵌套建筑修改");
        var tx=new BuildingPlacement(player);
        try{
            ACTIVE.set(tx);
            BuildingSceneService.reading(player,()->{action.accept(tx);tx.settle();tx.checkPlacementProtection();return null;});
        }finally{ACTIVE.remove();}
        if(tx.changes.isEmpty())return;
        var cells=new LinkedHashMap<BlockPos,BuildingScene.Cell>();
        tx.changes.forEach((pos,state)->cells.put(pos,new BuildingScene.Cell(BlockStateParser.serialize(state))));
        BuildingSceneService.recordCells(player,cells);
        tx.commitHeadProfiles();
        if(tx.gameplay)for(var entity:tx.spawned)player.serverLevel().addFreshEntity(entity);
    }
    private void checkPlacementProtection(){
        if(!gameplay||placementSnapshots.isEmpty())return;
        var snapshots=List.copyOf(placementSnapshots.values());
        boolean denied=snapshots.size()==1?net.neoforged.neoforge.event.EventHooks.onBlockPlace(player,snapshots.getFirst(),placementFace)
                :net.neoforged.neoforge.event.EventHooks.onMultiBlockPlace(player,snapshots,placementFace);
        if(denied)throw new IllegalStateException("此位置的放置被区域保护拒绝");
        if(placementSnapshots.size()!=snapshots.size())throw new IllegalStateException("保护回调修改了额外方块，本次放置未提交");
    }
    private void commitHeadProfiles(){
        var level=player.serverLevel();
        for(var entry:headProfiles.entrySet()){
            var pos=entry.getKey();var state=changes.get(pos);
            if(state==null||!state.is(Blocks.PLAYER_HEAD)&&!state.is(Blocks.PLAYER_WALL_HEAD))continue;
            if(!BuildingNativeBackings.of(level).installed(pos)
                    ||!(level.getBlockEntity(pos) instanceof SkullBlockEntity skull)||skull.getOwnerProfile()!=null)continue;
            if(!skull.getBlockState().is(Blocks.PLAYER_HEAD)&&!skull.getBlockState().is(Blocks.PLAYER_WALL_HEAD))continue;
            // Existing coordinate-owned data wins when a different card reveals this head.
            // Only initialize a blank native backing after the whole structure was accepted.
            var profile=entry.getValue();skull.setOwner(profile);
            level.sendBlockUpdated(pos,skull.getBlockState(),skull.getBlockState(),Block.UPDATE_CLIENTS);
            if(!profile.isResolved())profile.resolve().thenAcceptAsync(resolved->{
                if(level.getServer().isStopped()||!level.hasChunkAt(pos)||level.getBlockEntity(pos)!=skull)return;
                var current=skull.getOwnerProfile();
                if(current!=profile&&!Objects.equals(current,resolved))return;
                skull.setOwner(resolved);
                level.sendBlockUpdated(pos,skull.getBlockState(),skull.getBlockState(),Block.UPDATE_CLIENTS);
            },level.getServer()).exceptionally(error->{
                com.reality.neoforge.RealityMod.LOGGER.warn("Building head skin resolution failed at {}",pos,error);return null;
            });
        }
    }
    private void settle(){
        var level=player.level();
        while(!shapes.isEmpty()){
            var changed=shapes.removeFirst();
            for(var direction:Direction.values()){
                if(++work>16384)throw new IllegalArgumentException("关联更新过多，整批修改未保存");
                var pos=changed.relative(direction);if(!level.hasChunkAt(pos))continue;
                var before=level.getBlockState(pos);
                var after=before.updateShape(direction.getOpposite(),level.getBlockState(changed),level,pos,changed);
                // Vines defer unsupported removal to a scheduled world tick. There is no real
                // world tick for virtual structure, so settle that survival check here.
                if(after.getBlock() instanceof GrowingPlantBlock&&!after.canSurvive(level,pos))after=Blocks.AIR.defaultBlockState();
                if(after!=before)write(level,pos,after);
            }
        }
    }
}

package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.mixin.BuildingBlockItemAccess;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.context.BlockPlaceContext;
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
    private int work;
    private BuildingPlacement(ServerPlayer player){this.player=player;}
    public static boolean active(Level level){var tx=ACTIVE.get();return tx!=null&&tx.player.level()==level;}
    public static boolean active(){return ACTIVE.get()!=null;}
    public static BlockState read(Level level,BlockPos pos,BlockState fallback){
        var tx=ACTIVE.get();return tx!=null&&tx.player.level()==level?tx.changes.getOrDefault(pos,fallback):fallback;
    }
    public static boolean write(Level level,BlockPos pos,BlockState state){
        var tx=ACTIVE.get();if(tx==null||tx.player.level()!=level)throw new IllegalStateException("No building transaction");
        if(level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos)||!level.hasChunkAt(pos))throw new IllegalArgumentException("关联方块超出世界或已加载范围");
        var previous=level.getBlockState(pos);if(previous==state)return false;
        if(++tx.work>16384)throw new IllegalArgumentException("本次放置的关联更新过多，整批修改未保存");
        pos=pos.immutable();tx.changes.put(pos,state);tx.entities.remove(pos);tx.shapes.add(pos);return true;
    }
    /** Never expose a live machine/container to a speculative callback. */
    public static BlockEntity entity(Level level,BlockPos pos){
        var tx=ACTIVE.get();if(tx.entities.containsKey(pos))return tx.entities.get(pos);
        var state=level.getBlockState(pos);
        var detached=state.getBlock() instanceof EntityBlock block?block.newBlockEntity(pos.immutable(),state):null;
        tx.entities.put(pos.immutable(),detached);return detached;
    }
    public static void entity(Level level,BlockPos pos,BlockEntity value){ACTIVE.get().entities.put(pos.immutable(),value);}

    static void place(ServerPlayer player,InteractionHand hand,BlockHitResult hit)throws Exception{
        prepare(player,tx->{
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
    private static void prepare(ServerPlayer player,java.util.function.Consumer<BuildingPlacement> action)throws Exception{
        if(ACTIVE.get()!=null)throw new IllegalStateException("不能嵌套建筑修改");
        var tx=new BuildingPlacement(player);
        try{
            ACTIVE.set(tx);
            BuildingSceneService.reading(player,()->{action.accept(tx);tx.settle();return null;});
        }finally{ACTIVE.remove();}
        if(tx.changes.isEmpty())return;
        var cells=new LinkedHashMap<BlockPos,BuildingScene.Cell>();
        tx.changes.forEach((pos,state)->cells.put(pos,new BuildingScene.Cell(BlockStateParser.serialize(state))));
        BuildingSceneService.recordCells(player,cells);
        tx.commitHeadProfiles();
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

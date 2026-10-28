package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.ItemBlueprint;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.shapes.*;
import java.util.*;
public final class BlueprintBlock extends BaseEntityBlock {
    public static final MapCodec<BlueprintBlock> CODEC=simpleCodec(BlueprintBlock::new);
    public BlueprintBlock(Properties props){super(props);}
    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return CODEC;}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new BlueprintBlockEntity(pos,state);}
    @Override public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level,BlockState state,net.minecraft.world.level.block.entity.BlockEntityType<T> type){return level.isClientSide()?null:createTickerHelper(type,BlueprintBlocks.ENTITY.get(),(world,pos,s,entity)->BlueprintBlockRuntime.tick(entity));}
    @Override protected RenderShape getRenderShape(BlockState state){return RenderShape.MODEL;}
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,net.minecraft.world.phys.BlockHitResult hit){
        var block=entity(level,pos);if(block==null)return net.minecraft.world.InteractionResult.PASS;
        var definition=block.definition().orElse(null);var resolved=block.resolve(player);if(definition==null||resolved==null||!definition.properties(resolved).interactable())return net.minecraft.world.InteractionResult.PASS;
        // Predict consumption for a configured interaction; otherwise one click can try both hands.
        if(level.isClientSide()&&block.predictsInteraction(resolved.stateId()))return net.minecraft.world.InteractionResult.SUCCESS;
        boolean ran=player instanceof net.minecraft.server.level.ServerPlayer p&&BlueprintBlockRuntime.interact(block,p);
        if(BlueprintContainers.selected(block,player)==null)return ran?net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide()):net.minecraft.world.InteractionResult.PASS;
        if(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)BlueprintContainers.open(block,serverPlayer);
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide());
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!state.is(next.getBlock())){var block=entity(level,pos);if(block!=null){BlueprintDeferredRuntime.destroyedBlock(block);BlueprintContainers.removed(block);}}
        super.onRemove(state,level,pos,next,moving);
    }
    public static BlockState visual(ItemBlueprint.Resolved resolved){if(resolved==null)return Blocks.BARRIER.defaultBlockState();var id=ResourceLocation.tryParse(resolved.appearance());return id==null||!BuiltInRegistries.BLOCK.containsKey(id)?Blocks.BARRIER.defaultBlockState():BuiltInRegistries.BLOCK.get(id).defaultBlockState();}
    private static BlueprintBlockEntity entity(BlockGetter level,BlockPos pos){return level.getBlockEntity(pos) instanceof BlueprintBlockEntity b?b:null;}
    private static Player player(CollisionContext context){return context instanceof EntityCollisionContext e&&e.getEntity() instanceof Player p?p:null;}
    @Override protected VoxelShape getCollisionShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){var b=entity(level,pos);if(b==null)return Shapes.block();var d=b.definition().orElse(null);var r=b.resolve(player(context));if(d==null||r==null)return Shapes.block();return d.properties(r).passable()?Shapes.empty():visual(r).getCollisionShape(level,pos,context);}
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){var b=entity(level,pos);if(b==null)return Shapes.block();var d=b.definition().orElse(null);var r=b.resolve(player(context));if(d==null||r==null)return Shapes.block();return d.properties(r).interactable()?visual(r).getShape(level,pos,context):Shapes.empty();}
    @Override protected float getDestroyProgress(BlockState state,Player player,BlockGetter level,BlockPos pos){var b=entity(level,pos);if(b==null)return 0;var d=b.definition().orElse(null);var r=b.resolve(player);if(d==null||r==null)return 0;var p=d.properties(r);if(p.unbreakable()||!p.interactable())return 0;var visual=visual(r);double hardness=p.hardness()==null?visual.getDestroySpeed(level,pos):p.hardness();if(hardness<0)return 0;if(hardness==0)return 1;return (float)(player.getDigSpeed(visual,pos)/hardness/(net.neoforged.neoforge.event.EventHooks.doPlayerHarvestCheck(player,visual,level,pos)?30:100));}
    @Override protected List<ItemStack> getDrops(BlockState state,LootParams.Builder builder){
        if(!(builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof BlueprintBlockEntity b))return List.of();
        var entity=builder.getOptionalParameter(LootContextParams.THIS_ENTITY);var r=b.resolve(entity instanceof Player p?p:null);var d=b.definition().orElse(null);if(r==null||d==null)return List.of();String drop=d.properties(r).drop();
        if(drop.equals("none"))return List.of();if(drop.equals("inherit"))return visual(r).getDrops(builder.withParameter(LootContextParams.BLOCK_STATE,visual(r)));
        var key=ResourceLocation.tryParse(drop);return key!=null&&BuiltInRegistries.ITEM.containsKey(key)?List.of(new ItemStack(BuiltInRegistries.ITEM.get(key))):List.of();
    }
}

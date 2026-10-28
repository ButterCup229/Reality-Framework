package com.reality.neoforge.creator.building;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Set;

/** Functional data remains native and coordinate-owned; cards only control its visible form. */
public final class BuildingSceneBlocks {
    public static final TagKey<Block> PRESERVED=TagKey.create(Registries.BLOCK,ResourceLocation.fromNamespaceAndPath("reality","building_scene_preserved"));
    private static final Set<String> INTERACTION_METHODS=Set.of("useItemOn","useWithoutItem","getMenuProvider","attack");
    // Inspect each block class once, not once per collision query or recorded cell.
    private static final ClassValue<Boolean> INTERACTIVE=new ClassValue<>(){
        @Override protected Boolean computeValue(Class<?> type){
            try{
                for(var current=type;current!=null&&current!=Block.class;current=current.getSuperclass())
                    for(var method:current.getDeclaredMethods())if(INTERACTION_METHODS.contains(method.getName()))return true;
                return false;
            }catch(LinkageError|SecurityException unavailable){return true;}
        }
    };
    public static boolean shared(BlockState state){
        if(state==null)return true;
        var block=state.getBlock();
        if(state.hasBlockEntity()||block instanceof EntityBlock||state.is(PRESERVED)||!state.getFluidState().isEmpty()
                ||state.isSignalSource()||state.hasAnalogOutputSignal()||block instanceof BaseRailBlock
                ||block instanceof PistonBaseBlock||block instanceof PistonHeadBlock||block instanceof DoublePlantBlock)return true;
        // Fences' lead attachment must not prevent ordinary structural fence recording.
        return !(block instanceof FenceBlock)&&INTERACTIVE.get(block.getClass());
    }
    private BuildingSceneBlocks(){}
}

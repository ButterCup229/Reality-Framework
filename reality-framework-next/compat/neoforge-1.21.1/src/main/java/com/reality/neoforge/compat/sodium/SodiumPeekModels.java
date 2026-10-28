package com.reality.neoforge.compat.sodium;

import com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.client.resources.model.WeightedBakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedEntry;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Inspect all vanilla random variants, not just the variant chosen at one coordinate.
 * No model references survive a capture/resource reload; unknown classes fail closed. */
public final class SodiumPeekModels {
    private static final Field VARIANTS=variantsField();
    private SodiumPeekModels() {}
    /** These vanilla blocks have no static terrain mesh. Their already-existing render-thread
     * proxies draw the animated part; workers see states/shapes only, never a BE or its data. */
    public static boolean separateAnimated(BlockState state){
        var type=state.getBlock().getClass();
        return state.getRenderShape()==net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED
                && (type==net.minecraft.world.level.block.ChestBlock.class||type==net.minecraft.world.level.block.TrappedChestBlock.class
                ||type==net.minecraft.world.level.block.EnderChestBlock.class||type==net.minecraft.world.level.block.BedBlock.class
                ||type==net.minecraft.world.level.block.SkullBlock.class||type==net.minecraft.world.level.block.WallSkullBlock.class);
    }
    public static boolean supports(BakedModel model,BlockState state,long seed){return supports(model,state,seed,0);}
    private static boolean supports(BakedModel model,BlockState state,long seed,int depth){
        if(model==null||depth>8)return false;
        if(model.getClass()==RealityVisualBakedModelWrapper.class)
            return supports(((RealityVisualBakedModelWrapper)model).peekBaseModel(),state,seed,depth+1);
        if(model.getClass()==WeightedBakedModel.class){
            if(VARIANTS==null)return false;
            try{
                var entries=(List<?>)VARIANTS.get(model);
                if(entries.isEmpty()||entries.size()>256)return false;
                for(var entry:entries){
                    if(!(entry instanceof WeightedEntry.Wrapper<?> weighted)||!(weighted.data() instanceof BakedModel child)
                            ||!supports(child,state,seed,depth+1))return false;
                }
                return true;
            }catch(IllegalAccessException|ClassCastException failure){return false;}
        }
        if(model.getClass()!=SimpleBakedModel.class)return false;
        for(var layer:model.getRenderTypes(state,RandomSource.create(seed),ModelData.EMPTY))
            if(layer!=RenderType.solid()&&layer!=RenderType.cutout()&&layer!=RenderType.cutoutMipped())return false;
        return true;
    }
    private static Field variantsField(){
        try{var field=WeightedBakedModel.class.getDeclaredField("list");return field.trySetAccessible()?field:null;}
        catch(ReflectiveOperationException|SecurityException failure){return null;}
    }
}

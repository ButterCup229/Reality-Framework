package com.reality.neoforge.item.blueprint;
import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.ItemStack;
/** Only our carrier gets an extended count codec. Native component constraints stay unchanged. */
public final class BlueprintStackCodec {
    private BlueprintStackCodec(){}
    public static Codec<ItemStack> extend(Codec<ItemStack> vanilla){
        return Codec.lazyInitialized(()->{
            Codec<ItemStack> large=RecordCodecBuilder.<ItemStack>create(i->i.group(
                ItemStack.ITEM_NON_AIR_CODEC.fieldOf("id").forGetter(ItemStack::getItemHolder),
                Codec.intRange(1,Integer.MAX_VALUE).fieldOf("count").forGetter(ItemStack::getCount),
                DataComponentPatch.CODEC.optionalFieldOf("components",DataComponentPatch.EMPTY).forGetter(ItemStack::getComponentsPatch)
            ).apply(i,ItemStack::new)).validate(s->BlueprintItem.id(s).isPresent()?DataResult.success(s):DataResult.error(()->"Extended stacks require Reality item identity"));
            return new Codec<ItemStack>(){
                public <T> DataResult<com.mojang.datafixers.util.Pair<ItemStack,T>> decode(DynamicOps<T> ops,T input){
                    var count=ops.getMap(input).flatMap(m->m.get("count")==null?DataResult.<Number>error(()->"No count"):ops.getNumberValue(m.get("count"))).result();
                    if(count.isPresent() && count.get().doubleValue()>99) {
                        double value=count.get().doubleValue();
                        if(!Double.isFinite(value)||value>Integer.MAX_VALUE||value!=Math.rint(value))
                            return DataResult.error(()->"Item count must be a positive 32-bit integer");
                        return large.decode(ops,input);
                    }
                    return vanilla.decode(ops,input);
                }
                public <T> DataResult<T> encode(ItemStack stack,DynamicOps<T> ops,T prefix){
                    return stack.getCount()>99?large.encode(stack,ops,prefix):vanilla.encode(stack,ops,prefix);
                }
            };
        });
    }
}

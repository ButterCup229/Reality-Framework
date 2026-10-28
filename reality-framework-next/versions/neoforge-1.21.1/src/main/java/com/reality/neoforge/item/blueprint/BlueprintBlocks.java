package com.reality.neoforge.item.blueprint;
import net.neoforged.neoforge.registries.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
public final class BlueprintBlocks {
    public static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("reality");
    public static final DeferredBlock<BlueprintBlock> BLOCK=BLOCKS.register("crafted_block",()->new BlueprintBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(1).noOcclusion().dynamicShape()));
    public static final DeferredRegister<BlockEntityType<?>> ENTITIES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"reality");
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<BlueprintBlockEntity>> ENTITY=ENTITIES.register("crafted_block",()->BlockEntityType.Builder.of(BlueprintBlockEntity::new,BLOCK.get()).build(null));
    public static void register(net.neoforged.bus.api.IEventBus bus){BLOCKS.register(bus);ENTITIES.register(bus);}
}

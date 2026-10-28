package com.reality.neoforge.compat.mixin;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="com.moulberry.axiom.packets.AxiomServerboundRequestChunkData",remap=false)
public abstract class AxiomReadMixin {
    @Redirect(method="handle",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/chunk/LevelChunk;getSection(I)Lnet/minecraft/world/level/chunk/LevelChunkSection;"))
    private LevelChunkSection reality$section(LevelChunk chunk,int index,MinecraftServer server,ServerPlayer player){return BuildingSceneService.externalSection(player,chunk,index);}
    @Redirect(method="handle",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity reality$entity(ServerLevel level,BlockPos pos,MinecraftServer server,ServerPlayer player){
        var entity=level.getBlockEntity(pos);if(entity==null||level!=player.serverLevel())return entity;
        return BuildingSceneService.visual(player,pos,entity.getBlockState()).getBlock()==entity.getBlockState().getBlock()?entity:null;
    }
}

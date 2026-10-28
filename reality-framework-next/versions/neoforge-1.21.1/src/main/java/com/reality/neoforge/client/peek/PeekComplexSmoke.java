package com.reality.neoforge.client.peek;

import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.item.*;
import java.util.*;

/** Real AE ModelData, cross-section fluid/adjacency, shared data and native multiblock rendering. */
final class PeekComplexSmoke {
    private static final BlockPos ORIGIN=new BlockPos(0,256,0),CABLE=new BlockPos(8,261,5),CHEST=new BlockPos(4,261,5),HEAD=new BlockPos(5,261,5),WALL=new BlockPos(6,261,5);
    private static final UUID SKIN=UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static int phase,ticks;private static boolean started;private static volatile boolean ready;private static volatile Throwable failure;
    private static ChestBlockEntity chest;private static BlockEntity cable;
    static boolean tick(Minecraft mc)throws Exception{
        if(failure!=null)throw new AssertionError("Complex server setup",failure);
        if(!started){started=true;server(mc,()->setup(mc));return false;}
        if(!ready||mc.getOverlay()!=null||++ticks<60)return false;
        if(phase==0){
            validate(mc);capture(mc,"before-reload");phase++;ticks=0;ready=false;
            mc.reloadResourcePacks().whenComplete((v,e)->{failure=e;ready=true;});return false;
        }
        if(phase==1){
            validate(mc);capture(mc,"after-reload");phase++;ticks=0;
            server(mc,()->{
                var level=mc.getSingleplayerServer().overworld();
                check(level.getBlockEntity(CHEST)==chest&&chest.getItem(0).is(Items.DIAMOND)&&chest.getItem(0).getCount()==7,"rendering/reload keeps live shared chest data");
                check(level.getBlockEntity(CABLE)==cable,"rendering never replaces/ticks a cloned AE machine");
                var host=Class.forName("appeng.api.parts.IPartHost");check(!(boolean)host.getMethod("isEmpty").invoke(cable),"AE cable parts unchanged");
                RealityMod.LOGGER.info("SODIUM_COMPLEX_DATA_PASS chest inventory=7 diamonds; same AE live identity/parts; no render-time world writes");
            });return false;
        }
        RealityMod.LOGGER.info("SODIUM_COMPLEX_MATRIX_PASS real_ae=true floor_wall_profiles=true fluid_halo=true bed_door=true resource_reload=true");return true;
    }
    private static void setup(Minecraft mc)throws Exception{
        var server=mc.getSingleplayerServer();var p=server.getPlayerList().getPlayer(mc.player.getUUID());var level=p.serverLevel();
        var commands=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for(var s:List.of("fill 0 260 0 31 260 12 stone","fill 0 261 0 31 265 9 air","fill 0 261 10 31 265 10 stone"))server.getCommands().performPrefixedCommand(commands,s);
        level.setBlock(CHEST,Blocks.CHEST.defaultBlockState(),3);chest=(ChestBlockEntity)level.getBlockEntity(CHEST);chest.setItem(0,new ItemStack(Items.DIAMOND,7));
        level.setBlock(HEAD,Blocks.PLAYER_HEAD.defaultBlockState(),3);
        level.setBlock(WALL.south(),Blocks.STONE.defaultBlockState(),3);level.setBlock(WALL,Blocks.PLAYER_WALL_HEAD.defaultBlockState().setValue(WallSkullBlock.FACING,Direction.NORTH),3);
        for(var pos:List.of(HEAD,WALL)){
            var profile=new com.mojang.authlib.GameProfile(SKIN,"ComplexQA");profile.getProperties().put("textures",new com.mojang.authlib.properties.Property("textures",Base64.getEncoder().encodeToString("{\"textures\":{}}".getBytes(java.nio.charset.StandardCharsets.UTF_8))));
            ((SkullBlockEntity)level.getBlockEntity(pos)).setOwner(new net.minecraft.world.item.component.ResolvableProfile(profile));level.sendBlockUpdated(pos,level.getBlockState(pos),level.getBlockState(pos),3);
        }
        var part=BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:fluix_glass_cable"));check(part!=Items.AIR,"actual AE jar loaded");
        var api=Class.forName("appeng.api.parts.PartHelper");var partItem=Class.forName("appeng.api.parts.IPartItem");
        var set=api.getMethod("setPart",net.minecraft.server.level.ServerLevel.class,BlockPos.class,Direction.class,net.minecraft.world.entity.player.Player.class,partItem);
        for(var pos:List.of(CABLE,CABLE.east()))check(set.invoke(null,level,pos,null,p,part)!=null,"native cable part placement");cable=level.getBlockEntity(CABLE);
        level.setBlock(CABLE.east(2),BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:controller")).defaultBlockState(),3);
        var bed=new BlockPos(11,261,5);level.setBlock(bed,Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.SOUTH).setValue(BedBlock.PART,BedPart.FOOT),18);
        level.setBlock(bed.south(),Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.SOUTH).setValue(BedBlock.PART,BedPart.HEAD),18);
        var door=new BlockPos(12,261,5);level.setBlock(door,Blocks.OAK_DOOR.defaultBlockState(),18);level.setBlock(door.above(),Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),18);
        for(var pos:List.of(new BlockPos(15,261,7),new BlockPos(16,261,7)))level.setBlock(pos,Blocks.WATER.defaultBlockState(),18);
        level.setBlock(new BlockPos(15,261,8),Blocks.OAK_FENCE.defaultBlockState().setValue(FenceBlock.EAST,true),18);
        level.setBlock(new BlockPos(16,261,8),Blocks.OAK_FENCE.defaultBlockState().setValue(FenceBlock.WEST,true),18);
        level.setBlock(new BlockPos(14,261,4),Blocks.RED_STAINED_GLASS.defaultBlockState(),18);level.setBlock(new BlockPos(14,261,6),Blocks.BLUE_STAINED_GLASS.defaultBlockState(),18);
    }
    private static void validate(Minecraft mc)throws Exception{
        check(PeekSession.visible(),"formal window active");var level=mc.level;
        var states=new HashMap<BlockPos,BlockState>();for(var p:BlockPos.betweenClosed(ORIGIN.offset(-1,-1,-1),ORIGIN.offset(17,17,17)))states.put(p.immutable(),level.getBlockState(p));
        var view=new PeekBlockView(level,states);
        check(!view.getFluidState(new BlockPos(15,261,7)).isEmpty()&&!view.getFluidState(new BlockPos(16,261,7)).isEmpty(),"fluid survives section halo");
        check(view.getBlockState(new BlockPos(15,261,8)).getValue(FenceBlock.EAST)&&view.getBlockState(new BlockPos(16,261,8)).getValue(FenceBlock.WEST),"cross-section fence states connected");
        var real=level.getBlockEntity(CABLE);check(real!=null,"client received actual cable entity");
        var model=mc.getBlockRenderer().getBlockModel(level.getBlockState(CABLE));var data=view.modelData(model,CABLE,level.getBlockState(CABLE));
        check(!data.getProperties().isEmpty(),"non-empty AE native model data reaches fallback");
        var changed=new PeekBlockView(level,Map.of(CABLE,Blocks.AIR.defaultBlockState()));check(changed.getBlockEntity(CABLE)==null&&changed.getModelData(CABLE)==net.neoforged.neoforge.client.model.data.ModelData.EMPTY,"changed appearance cannot borrow hidden machine data");
        var isolated=new HashMap<BlockPos,BlockState>();for(var p:states.keySet())isolated.put(p,Blocks.AIR.defaultBlockState());isolated.put(CABLE,level.getBlockState(CABLE));
        try(var mesh=new PeekMesh(ORIGIN,new PeekSceneSnapshot(Map.of(),isolated,List.of(),Map.of()))){check(!mesh.parts.isEmpty()&&mesh.parts.stream().mapToInt(part->part.vertices().size()).sum()>0,"actual cable geometry exists (not empty cable_bus)");}
        for(var pos:List.of(HEAD,WALL)){
            var source=(SkullBlockEntity)level.getBlockEntity(pos);check(source!=null&&source.getOwnerProfile()!=null&&SKIN.equals(source.getOwnerProfile().gameProfile().getId()),"native head public profile received");
            var copy=(SkullBlockEntity)((EntityBlock)source.getBlockState().getBlock()).newBlockEntity(pos,source.getBlockState());copy.setLevel(level);PeekBlockVisualData.sync(copy,source,level.getGameTime());
            check(SKIN.equals(copy.getOwnerProfile().gameProfile().getId()),"peek head retains exact shared profile");
        }
        check(level.getBlockState(new BlockPos(11,261,5)).getValue(BedBlock.PART)==BedPart.FOOT&&level.getBlockState(new BlockPos(11,261,6)).getValue(BedBlock.PART)==BedPart.HEAD,"both bed halves");
        check(level.getBlockState(new BlockPos(12,262,5)).getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER,"door upper half");
        check(org.lwjgl.opengl.GL11.glGetError()==0,"no GL error in complex scene");
    }
    private static void capture(Minecraft mc,String label){net.minecraft.client.Screenshot.grab(mc.gameDirectory,"sodium-complex-"+label+".png",mc.getMainRenderTarget(),m->{});}
    private interface Work{void run()throws Exception;}
    private static void server(Minecraft mc,Work work){ready=false;mc.getSingleplayerServer().execute(()->{try{work.run();ready=true;}catch(Throwable e){failure=e;}});}
    private static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
}

package com.reality.neoforge.compat;

import com.reality.neoforge.creator.building.BuildingExternalEdits;
import com.reality.neoforge.creator.building.BuildingSceneService;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.fml.ModList;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.*;

/** Axiom 6.1.3's Connector-mapped public buffer boundary. No Axiom classes are
 * referenced until its optional mixins run, and no third-party code is bundled. */
public final class AxiomBuildingCompat {
    private record BufferApi(Method entries,BlockState empty) {}
    private record BufferedSection(BlockPos section,PalettedContainer<BlockState> cells) {}
    private static final ClassValue<MethodHandle> OUTPUT_ADD=new ClassValue<>(){
        @Override protected MethodHandle computeValue(Class<?> type){
            try{return MethodHandles.publicLookup().findVirtual(type,"add",MethodType.methodType(boolean.class,int.class,int.class,int.class))
                    .asType(MethodType.methodType(void.class,Object.class,int.class,int.class,int.class));}
            catch(ReflectiveOperationException error){throw new IllegalStateException("Axiom 输出选区接口不匹配",error);}
        }
    };
    private static final ClassValue<BufferApi> API=new ClassValue<>(){
        @Override protected BufferApi computeValue(Class<?> type){try{return new BufferApi(type.getMethod("entrySet"),(BlockState)type.getField("EMPTY_STATE").get(null));}catch(ReflectiveOperationException e){throw new IllegalStateException("Axiom 方块缓冲接口不匹配",e);}}
    };
    private record PermissionApi(Method hasPermission, Method canUseAxiom, Map<String,Object> values) {}
    private static final ClassValue<PermissionApi> PERMISSIONS = new ClassValue<>() {
        @Override protected PermissionApi computeValue(Class<?> type) {
            try {
                var server = Class.forName("com.moulberry.axiom.AxiomServer");
                var values = new HashMap<String,Object>();
                for (String name : List.of("BUILD_PLACE", "BUILD_SECTION", "EDITOR_USE", "PLAYER_GAMEMODE_SPECTATOR")) {
                    values.put(name, type.getField(name).get(null));
                }
                return new PermissionApi(server.getMethod("hasPermission", ServerPlayer.class, type),
                        server.getMethod("canUseAxiom", ServerPlayer.class, type), Map.copyOf(values));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Axiom 权限接口不匹配", error);
            }
        }
    };

    /** Axiom EditorUI uses spectator mode. This gate is limited to its supported
     * build editor permissions and is safe to call with Axiom absent. */
    public static boolean spectatorEditor(ServerPlayer player) {
        if (!player.isSpectator() || !player.hasPermissions(2)) return false;
        boolean supported = ModList.get().getModContainerById("axiom")
                .map(mod -> mod.getModInfo().getVersion().toString().equals("6.1.3")).orElse(false);
        if (!supported) return false;
        try {
            return nativePermission(player, "EDITOR_USE", true)
                    && nativePermission(player, "PLAYER_GAMEMODE_SPECTATOR", true)
                    && nativePermission(player, "BUILD_SECTION", true);
        } catch (ReflectiveOperationException | RuntimeException error) {
            return false;
        }
    }

    private static boolean allowed(ServerPlayer player, String permission, boolean directLocalBuffer) throws ReflectiveOperationException {
        if (!player.hasPermissions(2)) return false;
        if (!player.isCreative() && !spectatorEditor(player)) return false;
        return nativePermission(player, permission, directLocalBuffer);
    }

    private static boolean nativePermission(ServerPlayer p,String permission,boolean directLocalBuffer)throws ReflectiveOperationException{
        var type=Class.forName("com.moulberry.axiom.restrictions.AxiomPermission");
        var api = PERMISSIONS.get(type);
        // Axiom 6.1.3 Dispatcher submits local-host buffers directly to the integrated
        // server. It need not register that owner in activeAxiomPlayers. Only this
        // server-owned UUID may omit the network-session check; guests still need it.
        var owner=p.server.getSingleplayerProfile();
        boolean localOwner=directLocalBuffer&&p.server.isSingleplayer()&&owner!=null&&p.getUUID().equals(owner.getId());
        Method method = localOwner ? api.hasPermission() : api.canUseAxiom();
        return (boolean)method.invoke(null, p, api.values().get(permission));
    }
    public static void notice(ServerPlayer p,String message){p.sendSystemMessage(Component.literal("[建筑 · Axiom] "+message));}
    public static boolean blocks(ServerPlayer p,Map<BlockPos,BlockState> blocks){
        boolean edit=BuildingSceneService.externalRecording(p);
        if(!edit&&blocks.keySet().stream().noneMatch(pos->BuildingSceneService.externalProtected(p,p.serverLevel(),pos,pos)))return false;
        try{
            if(!allowed(p,"BUILD_PLACE",false)){BuildingSceneService.externalCorrect(p,blocks.keySet());return true;}
            if(!edit)throw new IllegalStateException("当前显示建筑覆盖；请锁定一张建筑卡再修改，或切到编辑原始世界");
            var snapshot=new LinkedHashMap<BlockPos,BlockState>();
            blocks.forEach((pos,state)->snapshot.put(pos.immutable(),state));
            var it=snapshot.entrySet().iterator();
            BuildingExternalEdits.submit(p,new BuildingExternalEdits.Cursor(){
                public boolean hasNext(){return it.hasNext();}
                public Map<BlockPos,BlockState> next(){var result=new LinkedHashMap<BlockPos,BlockState>();for(int n=0;n<4096&&it.hasNext();n++){var e=it.next();result.put(e.getKey().immutable(),e.getValue());}return result;}
            });
        }catch(Exception e){notice(p,e.getMessage());BuildingSceneService.externalCorrect(p,blocks.keySet());}
        return true;
    }
    @SuppressWarnings("unchecked")
    public static boolean buffer(ServerPlayer p,ServerLevel level,Object buffer,Object outputRegion){
        if(p==null)return false;
        Set<Long2ObjectMap.Entry<PalettedContainer<BlockState>>> entries=null;
        try{
            var api=API.get(buffer.getClass());entries=(Set<Long2ObjectMap.Entry<PalettedContainer<BlockState>>>)api.entries.invoke(buffer);
            boolean edit=BuildingSceneService.externalRecording(p);
            if(!edit&&entries.stream().noneMatch(e->{var s=BlockPos.of(e.getLongKey());var min=new BlockPos(s.getX()<<4,s.getY()<<4,s.getZ()<<4);return BuildingSceneService.externalProtected(p,level,min,min.offset(15,15,15));}))return false;
            if(!allowed(p,"BUILD_SECTION",true))throw new IllegalStateException("没有建筑卡的 Axiom 编辑权限");
            if(!edit)throw new IllegalStateException("当前显示建筑覆盖；请先锁定需要编辑的建筑卡");
            if(level!=p.serverLevel())throw new IllegalStateException("不能从当前建筑卡跨维度修改");
            // Axiom may retain/reuse its history buffer after this call returns.
            // Own the compressed section data for the entire asynchronous edit.
            var snapshot=new ArrayList<BufferedSection>(entries.size());
            for(var entry:entries)snapshot.add(new BufferedSection(BlockPos.of(entry.getLongKey()),entry.getValue().copy()));
            // This argument collects requested coordinates, including air. Axiom
            // reads and closes it after the call, so finish it synchronously and
            // never retain it in the deferred cursor. It is not an input mask.
            if(outputRegion!=null)fillOutputRegion(outputRegion,snapshot,api.empty);
            var it=snapshot.iterator();
            BuildingExternalEdits.submit(p,new BuildingExternalEdits.Cursor(){
                public boolean hasNext(){return it.hasNext();}
                public Map<BlockPos,BlockState> next()throws Exception{
                    var entry=it.next();var s=entry.section();var cells=entry.cells();var result=new LinkedHashMap<BlockPos,BlockState>();
                    for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                        var state=cells.get(x,y,z);if(state==api.empty)continue;int bx=(s.getX()<<4)+x,by=(s.getY()<<4)+y,bz=(s.getZ()<<4)+z;
                        result.put(new BlockPos(bx,by,bz),state);
                    }
                    return result;
                }
            });
            // NBT belongs to the coordinate's shared native backing, not to an appearance card.
            // Deliberately do not apply BlockBuffer.blockEntities over inventories/machine data.
        }catch(Exception e){notice(p,"操作被拦截，未写入原始世界："+e.getMessage());if(entries!=null&&level==p.serverLevel())for(var entry:entries)BuildingSceneService.externalCorrectSection(p,BlockPos.of(entry.getLongKey()));}
        return true;
    }
    private static void fillOutputRegion(Object region,List<BufferedSection> sections,BlockState empty){
        var add=OUTPUT_ADD.get(region.getClass());
        try{
            for(var entry:sections){
                var section=entry.section();
                for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                    if(entry.cells().get(x,y,z)!=empty)add.invokeExact(region,(section.getX()<<4)+x,(section.getY()<<4)+y,(section.getZ()<<4)+z);
                }
            }
        }catch(RuntimeException|Error error){throw error;}
        catch(Throwable error){throw new IllegalStateException("Axiom 输出选区填写失败",error);}
    }
    public static boolean guardNonStructural(ServerPlayer p){
        if(!BuildingSceneService.externalLocked(p))return false;
        notice(p,"建筑卡只录制方块结构；生物、群系和强制更新请在编辑原始世界模式使用");return true;
    }
    private AxiomBuildingCompat(){}
}

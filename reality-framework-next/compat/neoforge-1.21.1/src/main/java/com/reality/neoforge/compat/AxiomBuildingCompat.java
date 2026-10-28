package com.reality.neoforge.compat;

import com.reality.neoforge.creator.building.BuildingExternalEdits;
import com.reality.neoforge.creator.building.BuildingSceneService;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import java.lang.reflect.Method;
import java.util.*;

/** Axiom 6.1.3's Connector-mapped public buffer boundary. No Axiom classes are
 * referenced until its optional mixins run, and no third-party code is bundled. */
public final class AxiomBuildingCompat {
    private record BufferApi(Method entries,BlockState empty) {}
    private static final ClassValue<BufferApi> API=new ClassValue<>(){
        @Override protected BufferApi computeValue(Class<?> type){try{return new BufferApi(type.getMethod("entrySet"),(BlockState)type.getField("EMPTY_STATE").get(null));}catch(ReflectiveOperationException e){throw new IllegalStateException("Axiom 方块缓冲接口不匹配",e);}}
    };
    private static boolean allowed(ServerPlayer p,String permission)throws ReflectiveOperationException{
        var type=Class.forName("com.moulberry.axiom.restrictions.AxiomPermission");
        Object value=type.getField(permission).get(null);
        return p.hasPermissions(2)&&p.isCreative()&&(boolean)Class.forName("com.moulberry.axiom.packets.AxiomServerboundPacket").getMethod("canUseAxiom",ServerPlayer.class,type).invoke(null,p,value);
    }
    public static void notice(ServerPlayer p,String message){p.sendSystemMessage(Component.literal("[建筑 · Axiom] "+message));}
    public static boolean blocks(ServerPlayer p,Map<BlockPos,BlockState> blocks){
        boolean edit=BuildingSceneService.externalRecording(p);
        if(!edit&&blocks.keySet().stream().noneMatch(pos->BuildingSceneService.externalProtected(p,p.serverLevel(),pos,pos)))return false;
        try{
            if(!allowed(p,"BUILD_PLACE")){BuildingSceneService.externalCorrect(p,blocks.keySet());return true;}
            if(!edit)throw new IllegalStateException("当前显示建筑覆盖；请锁定一张建筑卡再修改，或切到编辑原始世界");
            var it=blocks.entrySet().iterator();
            BuildingExternalEdits.submit(p,new BuildingExternalEdits.Cursor(){
                public boolean hasNext(){return it.hasNext();}
                public Map<BlockPos,BlockState> next(){var result=new LinkedHashMap<BlockPos,BlockState>();for(int n=0;n<4096&&it.hasNext();n++){var e=it.next();result.put(e.getKey().immutable(),e.getValue());}return result;}
            });
        }catch(Exception e){notice(p,e.getMessage());BuildingSceneService.externalCorrect(p,blocks.keySet());}
        return true;
    }
    @SuppressWarnings("unchecked")
    public static boolean buffer(ServerPlayer p,ServerLevel level,Object buffer,Object mask){
        if(p==null)return false;
        Set<Long2ObjectMap.Entry<PalettedContainer<BlockState>>> entries=null;
        try{
            var api=API.get(buffer.getClass());entries=(Set<Long2ObjectMap.Entry<PalettedContainer<BlockState>>>)api.entries.invoke(buffer);
            boolean edit=BuildingSceneService.externalRecording(p);
            if(!edit&&entries.stream().noneMatch(e->{var s=BlockPos.of(e.getLongKey());var min=new BlockPos(s.getX()<<4,s.getY()<<4,s.getZ()<<4);return BuildingSceneService.externalProtected(p,level,min,min.offset(15,15,15));}))return false;
            if(!allowed(p,"BUILD_SECTION"))throw new IllegalStateException("没有建筑卡的 Axiom 编辑权限");
            if(!edit)throw new IllegalStateException("当前显示建筑覆盖；请先锁定需要编辑的建筑卡");
            if(level!=p.serverLevel())throw new IllegalStateException("不能从当前建筑卡跨维度修改");
            Method contains=mask==null?null:mask.getClass().getMethod("contains",int.class,int.class,int.class);var it=entries.iterator();
            BuildingExternalEdits.submit(p,new BuildingExternalEdits.Cursor(){
                public boolean hasNext(){return it.hasNext();}
                public Map<BlockPos,BlockState> next()throws Exception{
                    var entry=it.next();var s=BlockPos.of(entry.getLongKey());var cells=entry.getValue();var result=new LinkedHashMap<BlockPos,BlockState>();
                    for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
                        var state=cells.get(x,y,z);if(state==api.empty)continue;int bx=(s.getX()<<4)+x,by=(s.getY()<<4)+y,bz=(s.getZ()<<4)+z;
                        if(contains==null||(boolean)contains.invoke(mask,bx,by,bz))result.put(new BlockPos(bx,by,bz),state);
                    }
                    return result;
                }
            });
            // NBT belongs to the coordinate's shared native backing, not to an appearance card.
            // Deliberately do not apply BlockBuffer.blockEntities over inventories/machine data.
        }catch(Exception e){notice(p,"操作被拦截，未写入原始世界："+e.getMessage());if(entries!=null&&level==p.serverLevel())for(var entry:entries)BuildingSceneService.externalCorrectSection(p,BlockPos.of(entry.getLongKey()));}
        return true;
    }
    public static boolean guardNonStructural(ServerPlayer p){
        if(!BuildingSceneService.externalLocked(p))return false;
        notice(p,"建筑卡只录制方块结构；生物、群系和强制更新请在编辑原始世界模式使用");return true;
    }
    private AxiomBuildingCompat(){}
}

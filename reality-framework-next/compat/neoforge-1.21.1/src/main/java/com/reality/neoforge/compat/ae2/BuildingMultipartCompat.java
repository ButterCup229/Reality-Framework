package com.reality.neoforge.compat.ae2;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.lang.reflect.*;

/** Optional AE2 API boundary: native parts own their data, not building snapshots. */
public final class BuildingMultipartCompat {
    private static final class Api {
        static final Class<?> PART = partType();
        private static Class<?> partType() {
            try { return Class.forName("appeng.api.parts.IPartItem"); }
            catch (ClassNotFoundException e) { return null; }
        }
    }
    public record Placement(BlockPos pos, Direction side) {}
    public static boolean accepts(ItemStack stack) { return Api.PART != null && Api.PART.isInstance(stack.getItem()); }
    public static Placement target(ServerPlayer player, ItemStack stack, BlockHitResult hit) {
        try {
            var type = Class.forName("appeng.parts.PartPlacement");
            var placement = type.getMethod("getPartPlacement", Player.class, Level.class, ItemStack.class,
                    BlockPos.class, Direction.class, Vec3.class).invoke(null, player, player.level(), stack,
                    hit.getBlockPos(), hit.getDirection(), hit.getLocation());
            return placement == null ? null : new Placement((BlockPos) placement.getClass().getMethod("pos").invoke(placement),
                    (Direction) placement.getClass().getMethod("side").invoke(placement));
        } catch (ReflectiveOperationException e) { throw failure(e); }
    }
    private static void place(ServerPlayer player, ItemStack stack, Placement target) {
        try {
            Object part = Class.forName("appeng.parts.PartPlacement").getMethod("placePart", Player.class,
                    Level.class, Api.PART, DataComponentMap.class, BlockPos.class, Direction.class)
                    .invoke(null, player, player.level(), stack.getItem(), stack.getComponents(), target.pos(), target.side());
            if (part == null) throw new IllegalStateException("AE 部件不能安装在此位置或方向");
        } catch (ReflectiveOperationException e) { throw failure(e); }
    }
    public static void placeOrRestore(ServerPlayer player,ItemStack stack,Placement target,boolean hidden) {
        if(hidden)try{
            var entity=player.level().getBlockEntity(target.pos());
            var host=Class.forName("appeng.api.parts.IPartHost");
            var partClass=(Class<?>)Api.PART.getMethod("getPartClass").invoke(stack.getItem());
            var side=Class.forName("appeng.api.implementations.parts.ICablePart").isAssignableFrom(partClass)?null:target.side();
            var part=entity==null||!host.isInstance(entity)?null:host.getMethod("getPart",Direction.class).invoke(entity,side);
            if(part!=null){
                if(Class.forName("appeng.api.parts.IPart").getMethod("getPartItem").invoke(part)!=stack.getItem())
                    throw new IllegalStateException("此坐标已保存另一种 AE 部件；请先显示它再编辑，原数据已保留");
                return; // Revealing the same coordinate must not add or reset a shared part.
            }
        }catch(ReflectiveOperationException error){throw failure(error);}
        place(player,stack,target);
    }
    private static IllegalStateException failure(ReflectiveOperationException e) {
        Throwable cause = e instanceof InvocationTargetException invocation ? invocation.getCause() : e;
        return new IllegalStateException("AE 部件放置失败：" + cause.getMessage(), cause);
    }
}

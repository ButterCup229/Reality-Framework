package com.reality.neoforge.creator.content;
import com.reality.core.creator.content.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.*;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import com.mojang.authlib.GameProfile;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.world.item.*;
import net.minecraft.network.*;
import io.netty.buffer.Unpooled;
import java.util.*;
@GameTestHolder("reality_stack_qa") @PrefixGameTestTemplate(false)
public final class BlueprintStackGameTests {
    private static ItemBlueprint definition(int limit){return new ItemBlueprint(UUID.randomUUID(),"测试","minecraft:apple","",new ItemBlueprint.Capabilities(null,null,null,Set.of(),null,null,null,null,null,limit));}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    @GameTest(template="empty",timeoutTicks=40)
    public static void large_counts_storage_wire_slots_and_transfers(GameTestHelper h){
        for(int limit:new int[]{1,16,64,128,1024,Integer.MAX_VALUE}){
            var d=definition(limit);var stack=BlueprintItem.create(d);stack.setCount(limit);BlueprintStacks.normalize(stack);
            check(stack.getMaxStackSize()==limit,"configured limit "+limit);check(stack.getCount()==limit,"count retained");
            var saved=stack.save(h.getLevel().registryAccess());var restored=ItemStack.parse(h.getLevel().registryAccess(),saved).orElseThrow();
            check(restored.getCount()==limit&&restored.getMaxStackSize()==limit,"disk round trip "+limit);
            var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),h.getLevel().registryAccess());
            try{ItemStack.STREAM_CODEC.encode(buf,stack);var wire=ItemStack.STREAM_CODEC.decode(buf);check(wire.getCount()==limit&&wire.getMaxStackSize()==limit,"wire round trip");}finally{buf.release();}
            var box=new SimpleContainer(2);var slot=new Slot(box,0,0,0);check(slot.getMaxStackSize(stack)==limit,"slot limit");
            var one=stack.copyWithCount(1);box.setItem(0,one);var source=stack.copyWithCount(limit);BlueprintStackTransfer.move(List.of(slot,new Slot(box,1,0,0)),source,0,2,false);
            check((long)box.getItem(0).getCount()+box.getItem(1).getCount()+source.getCount()==(long)limit+1,"no loss during merge");
        }
        var ordinary=new ItemStack(Items.STONE);check(ordinary.getMaxStackSize()==64,"ordinary unchanged");
        var base=definition(1024);var stack=BlueprintItem.create(base);stack.setCount(500);var lowered=new ItemBlueprint(base.id(),base.name(),base.appearance(),base.description(),definition(16).capabilities());
        BlueprintStacks.configureLimit(stack,lowered);check(stack.getCount()==500&&stack.getMaxStackSize()==16,"lowering never truncates");
        check(ItemStack.parse(h.getLevel().registryAccess(),stack.save(h.getLevel().registryAccess())).orElseThrow().getCount()==500,"overfull save preserves count");
        h.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void real_menu_clicks_preserve_extreme_counts(GameTestHelper h) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "StackQA"));
        player.setGameMode(GameType.SURVIVAL);
        var box = new SimpleContainer(27);
        var menu = ChestMenu.threeRows(0, player.getInventory(), box);
        player.containerMenu = menu;
        var stack = BlueprintItem.create(definition(Integer.MAX_VALUE));
        box.setItem(0, stack.copyWithCount(Integer.MAX_VALUE));
        menu.clicked(0, 1, ClickType.PICKUP, player);
        check(menu.getCarried().getCount() == 1073741824 && box.getItem(0).getCount() == 1073741823, "right click max-int half");
        menu.clicked(0, 0, ClickType.PICKUP, player);
        check(menu.getCarried().isEmpty() && box.getItem(0).getCount() == Integer.MAX_VALUE, "left click merge restores exact count");
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        check(box.getItem(0).isEmpty(), "shift click empties source");
        check(player.getInventory().items.stream().mapToLong(ItemStack::getCount).sum() == Integer.MAX_VALUE, "shift click keeps all items");
        player.getInventory().clearContent();
        box.clearContent();
        // The float division and signed sum in the original drag code both overflow these cases.
        for (int type : new int[]{0, 1}) {
            box.setItem(0, stack.copyWithCount(Integer.MAX_VALUE - 3));
            box.setItem(1, stack.copyWithCount(17));
            menu.setCarried(stack.copyWithCount(Integer.MAX_VALUE));
            long before = (long) box.getItem(0).getCount() + box.getItem(1).getCount() + menu.getCarried().getCount();
            drag(menu, player, type);
            long after = (long) box.getItem(0).getCount() + box.getItem(1).getCount() + menu.getCarried().getCount();
            check(before == after && box.getItem(0).getCount() > 0 && menu.getCarried().getCount() >= 0, "drag count conservation " + type);
        }
        box.clearContent();
        menu.setCarried(stack.copyWithCount(Integer.MAX_VALUE));
        drag(menu, player, 0);
        check(box.getItem(0).getCount() == 1073741823 && box.getItem(1).getCount() == 1073741823 && menu.getCarried().getCount() == 1, "equal drag uses exact integer division");
        player.setGameMode(GameType.CREATIVE);
        drag(menu, player, 2);
        check(box.getItem(0).getCount() == Integer.MAX_VALUE && box.getItem(1).getCount() == Integer.MAX_VALUE && menu.getCarried().isEmpty(), "creative fill has no wraparound");
        var small = BlueprintItem.create(definition(16));
        box.setItem(0, small.copyWithCount(1));
        box.getItem(0).setCount(Integer.MAX_VALUE); // Existing inventory count after a definition limit is reduced.
        menu.setCarried(small.copyWithCount(Integer.MAX_VALUE));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        check(box.getItem(0).getCount() == Integer.MAX_VALUE && menu.getCarried().getCount() == Integer.MAX_VALUE, "overfull stacks do not reverse-insert or overflow");
        var restricted = new Slot(box, 2, 0, 0) { @Override public int getMaxStackSize() { return 1; } };
        check(restricted.getMaxStackSize(stack) == 1, "special slots retain their capacity");
        var first = BlueprintItem.create(definition(1024));
        var second = BlueprintItem.create(definition(1024));
        box.setItem(0, first.copyWithCount(10));
        menu.setCarried(second.copyWithCount(20));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        check(BlueprintItem.id(box.getItem(0)).equals(BlueprintItem.id(second)) && box.getItem(0).getCount() == 20 && menu.getCarried().getCount() == 10, "different content swaps rather than merges");
        menu.setCarried(ItemStack.EMPTY);
        box.clearContent();
        h.succeed();
    }

    private static void drag(AbstractContainerMenu menu, FakePlayer player, int type) {
        menu.clicked(-999, AbstractContainerMenu.getQuickcraftMask(0, type), ClickType.QUICK_CRAFT, player);
        for (int slot : new int[]{0, 1}) menu.clicked(slot, AbstractContainerMenu.getQuickcraftMask(1, type), ClickType.QUICK_CRAFT, player);
        menu.clicked(-999, AbstractContainerMenu.getQuickcraftMask(2, type), ClickType.QUICK_CRAFT, player);
    }

    @GameTest(template="empty",timeoutTicks=100)
    public static void dropped_stacks_merge_and_invalid_storage_is_rejected(GameTestHelper h) {
        var stack = BlueprintItem.create(definition(1024));
        var saved = (CompoundTag) stack.copyWithCount(500).save(h.getLevel().registryAccess());
        saved.putLong("count", 4294967796L);
        check(ItemStack.CODEC.parse(h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE), saved).error().isPresent(), "oversized saved count rejected rather than wrapped");
        var ordinary = (CompoundTag) new ItemStack(Items.STONE).save(h.getLevel().registryAccess());
        ordinary.putInt("count", 500);
        check(ItemStack.CODEC.parse(h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE), ordinary).error().isPresent(), "native items cannot use extended codec");
        var huge = BlueprintItem.create(definition(Integer.MAX_VALUE));
        check(!ItemEntity.areMergable(huge.copyWithCount(Integer.MAX_VALUE), huge.copyWithCount(1)), "entity sum cannot wrap");
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        var a = new ItemEntity(h.getLevel(), pos.getX()+.5, pos.getY(), pos.getZ()+.5, stack.copyWithCount(500));
        var b = new ItemEntity(h.getLevel(), pos.getX()+.5, pos.getY(), pos.getZ()+.5, stack.copyWithCount(400));
        for (var e : List.of(a, b)) { e.setNoGravity(true); e.setDeltaMovement(0, 0, 0); h.getLevel().addFreshEntity(e); }
        h.runAfterDelay(45, () -> {
            try {
                check(a.isRemoved() != b.isRemoved(), "native tick merges drops");
                check((a.isRemoved() ? b : a).getItem().getCount() == 900, "drop merge retains 900 items");
                h.succeed();
            } finally { a.discard(); b.discard(); }
        });
    }
}

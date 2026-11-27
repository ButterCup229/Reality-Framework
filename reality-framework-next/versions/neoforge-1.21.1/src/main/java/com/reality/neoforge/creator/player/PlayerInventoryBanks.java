package com.reality.neoforge.creator.player;

import com.google.gson.Gson;
import com.reality.core.creator.player.CanvasPlayerInventory;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameRules;
import java.util.*;

/** Native stacks, including components/third-party data, move rather than get regenerated.
 * Inactive banks live beside Inventory in the SAME atomic vanilla player save (ForgeData).
 * The active bank exists only in the real Inventory, never as a second withdrawable copy.
 */
public final class PlayerInventoryBanks {
    private static final String KEY = "reality:inventory_banks";
    private static final String HOLD = "reality:inventory_death_hold";
    private static final Gson JSON = new Gson();
    private record Snapshot(List<ItemStack> items, int selected) {}

    public static boolean managed(Player player) { return player.getPersistentData().contains(KEY); }
    public static String active(Player player) { return managed(player) ? root(player).getString("active") : CanvasPlayerInventory.ORIGINAL; }
    private static CompoundTag root(Player player) {
        var tag = player.getPersistentData().getCompound(KEY);
        if (tag.getInt("format") != 1 || !tag.contains("banks",Tag.TAG_COMPOUND) || !tag.contains("death",Tag.TAG_STRING))
            throw new IllegalStateException("背包存档格式无效，已停止切换并保留原件");
        CanvasPlayerInventory.profile(tag.getString("active"));
        var banks = tag.getCompound("banks");
        if (banks.size() > CanvasPlayerInventory.MAX_PROFILES || banks.contains(tag.getString("active")))
            throw new IllegalStateException("背包存档存在重复活动方案或超过容量，已保留原件");
        for (String key : banks.getAllKeys()) { CanvasPlayerInventory.profile(key); if (!banks.contains(key,Tag.TAG_COMPOUND)) throw new IllegalStateException("背包方案格式无效"); }
        return tag;
    }
    private static CompoundTag fresh() {
        var tag = new CompoundTag(); tag.putInt("format",1); tag.putString("active",CanvasPlayerInventory.ORIGINAL);
        tag.put("banks",new CompoundTag()); tag.putString("death",JSON.toJson(CanvasPlayerInventory.Death.VANILLA)); return tag;
    }
    /** Wait at a safe boundary instead of dropping a full cursor/crafting grid or racing a container. */
    public static boolean ready(ServerPlayer p) {
        if (!p.isAlive() || p.isRemoved() || p.isUsingItem() || p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return false;
        for (int i=1; i<=4; i++) if (p.inventoryMenu.getSlot(i).hasItem()) return false;
        return true;
    }
    /** Read-only preflight for event transactions, including opaque mod item components. */
    static void validateSelection(ServerPlayer player,CanvasPlayerInventory.Selection selection){
        if(player.getPersistentData().contains(HOLD))throw new IllegalStateException("上次死亡库存等待核对，未切换");
        var previous=managed(player)?root(player):fresh();var banks=previous.getCompound("banks");
        if(banks.contains(selection.profile()))decode(player,banks.getCompound(selection.profile()));
        else if(!previous.getString("active").equals(selection.profile())&&banks.size()>=CanvasPlayerInventory.MAX_PROFILES)throw new IllegalStateException("背包方案已达容量，未切换");
    }
    public static boolean select(ServerPlayer player, CanvasPlayerInventory.Selection selection) {
        if(player.getPersistentData().contains(HOLD))throw new IllegalStateException("上次死亡库存等待人工核对，未自动重放或切换");
        if (!managed(player) && selection.equals(CanvasPlayerInventory.Selection.BASE)) return true;
        var previous = managed(player) ? root(player) : fresh();
        String current = previous.getString("active"), wanted = selection.profile(), death = JSON.toJson(selection.death());
        if (current.equals(wanted)) {
            if (!previous.getString("death").equals(death)) { var next = previous.copy(); next.putString("death",death); player.getPersistentData().put(KEY,next); }
            return true;
        }
        if (!ready(player)) return false;
        var banks = previous.getCompound("banks");
        // Decode the complete destination before touching any real stack. Unknown mod items fail closed.
        var destination = banks.contains(wanted) ? decode(player,banks.getCompound(wanted)) : empty();
        var source = capture(player);
        var next = previous.copy(); var nextBanks = next.getCompound("banks");
        nextBanks.remove(wanted); nextBanks.put(current,encode(player,source));
        if (nextBanks.size() > CanvasPlayerInventory.MAX_PROFILES) throw new IllegalStateException("背包方案存储已达 64 套；旧方案保留，未切换");
        next.putString("active",wanted); next.putString("death",death);
        try {
            install(player,destination);
            player.getPersistentData().put(KEY,next);
        } catch (RuntimeException error) {
            install(player,source); player.getPersistentData().put(KEY,previous); throw error;
        }
        player.inventoryMenu.broadcastFullState();
        return true;
    }
    private static Snapshot empty() { return new Snapshot(new ArrayList<>(Collections.nCopies(41,ItemStack.EMPTY)),0); }
    private static Snapshot capture(Player player) {
        var items = new ArrayList<ItemStack>();
        for (int i=0;i<41;i++) items.add(player.getInventory().getItem(i).copy());
        return new Snapshot(items,player.getInventory().selected);
    }
    private static void install(Player player, Snapshot snapshot) {
        for (int i=0;i<41;i++) player.getInventory().setItem(i,snapshot.items().get(i).copy());
        player.getInventory().selected=snapshot.selected(); player.getInventory().setChanged();
    }
    private static CompoundTag encode(Player player, Snapshot snapshot) {
        var tag=new CompoundTag();var items=new ListTag();tag.putInt("selected",snapshot.selected());
        for(int i=0;i<41;i++)if(!snapshot.items().get(i).isEmpty()){
            var entry=new CompoundTag();entry.putInt("slot",i);entry.put("item",snapshot.items().get(i).save(player.registryAccess()));items.add(entry);
        }
        tag.put("items",items);return tag;
    }
    private static Snapshot decode(Player player, CompoundTag tag) {
        if(!tag.contains("items",Tag.TAG_LIST)||!tag.contains("selected",Tag.TAG_INT)||tag.getInt("selected")<0||tag.getInt("selected")>8)throw new IllegalStateException("背包快照无效，未替换现有物品");
        var list=tag.getList("items",Tag.TAG_COMPOUND);if(list.size()>41||list.size()!=((ListTag)tag.get("items")).size())throw new IllegalStateException("背包快照栏位无效");
        var result=empty();var seen=new HashSet<Integer>();
        for(var raw:list){var e=(CompoundTag)raw;int slot=e.getInt("slot");if(!e.contains("slot",Tag.TAG_INT)||slot<0||slot>40||!seen.add(slot)||!e.contains("item",Tag.TAG_COMPOUND))throw new IllegalStateException("背包快照栏位重复或无效");
            var stack=ItemStack.parse(player.registryAccess(),e.getCompound("item")).orElseThrow(()->new IllegalStateException("背包含无法读取的物品，请恢复对应 Mod；原件保留"));
            if(stack.isEmpty())throw new IllegalStateException("背包物品读取为空；原件保留");result.items().set(slot,stack);
        }
        return new Snapshot(result.items(),tag.getInt("selected"));
    }
    /** Invoked only by the native, confirmed death dropEquipment path, within NeoForge's drop capture. */
    public static boolean death(ServerPlayer player) {
        if(!managed(player))return false;
        try{return settleDeath(player);}
        catch(RuntimeException error){
            // A bad saved stack or an uncertain foreign drop hook must not crash the death path,
            // run vanilla's all-drop fallback, or replay an already emitted stack.
            player.getPersistentData().putBoolean(HOLD,true);
            com.reality.neoforge.RealityMod.LOGGER.error("Inventory death settlement for {} paused. Native/inactive inventory and any uncertain drops retained; do not automatically replay recovery entries.",player.getUUID(),error);
            return true;
        }
    }
    private static boolean settleDeath(ServerPlayer player) {
        if(player.getPersistentData().contains(HOLD))return true;
        var previous=root(player);if(previous.getBoolean("deathHandled"))return true;
        var policy=Objects.requireNonNull(JSON.fromJson(previous.getString("death"),CanvasPlayerInventory.Death.class));
        boolean keep=player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)||player.isSpectator();
        String active=previous.getString("active");var banks=previous.getCompound("banks");
        // Preflight every selected saved bank, then hand real drops to the normal captured-drop path.
        var snapshots=new LinkedHashMap<String,Snapshot>();snapshots.put(active,capture(player));
        for(String key:banks.getAllKeys()){
            boolean selected=false;for(int i=0;i<41;i++)selected|=policy.selects(key,active,i,keep);
            if(selected)snapshots.put(key,decode(player,banks.getCompound(key)));
        }
        var drops=new ArrayList<ItemStack>();var next=previous.copy();
        for(var entry:snapshots.entrySet()){
            var snapshot=entry.getValue();
            for(int slot=0;slot<41;slot++)if(policy.selects(entry.getKey(),active,slot,keep)){
                var stack=snapshot.items().get(slot);
                if(!stack.isEmpty()&&!EnchantmentHelper.has(stack,EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP))drops.add(stack);
                snapshot.items().set(slot,ItemStack.EMPTY);
            }
            if(!entry.getKey().equals(active))next.getCompound("banks").put(entry.getKey(),encode(player,snapshot));
        }
        next.putBoolean("deathHandled",true);
        var recovery=new ListTag();for(var stack:drops)recovery.add(stack.save(player.registryAccess()));
        next.put("uncertainDrops",recovery);
        install(player,snapshots.get(active));player.getPersistentData().put(KEY,next);
        // Do not retry after any uncertain drop hook failure: no second withdrawal is possible.
        for(var stack:drops){player.drop(stack,true,false);recovery.removeFirst();}
        next.remove("uncertainDrops");
        return true;
    }
    public static void clone(Player oldPlayer,Player newPlayer) {
        if(!managed(oldPlayer))return;
        var original=oldPlayer.getPersistentData().get(KEY);newPlayer.getPersistentData().put(KEY,original.copy());
        if(oldPlayer.getPersistentData().getBoolean(HOLD)){install(newPlayer,capture(oldPlayer));newPlayer.getPersistentData().putBoolean(HOLD,true);return;}
        var data=newPlayer.getPersistentData().getCompound(KEY);
        if(data.getBoolean("deathHandled"))install(newPlayer,capture(oldPlayer));
        data.remove("deathHandled");
    }
    private PlayerInventoryBanks() {}
}

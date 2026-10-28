package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.BookContent;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.network.creator.BookOpenPayload;
import com.reality.neoforge.network.creator.BookSavedPayload;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Server-issued edit sessions never grant template editing or access to a different stack. */
public final class BlueprintBooks {
    private static final String DATA="reality:book_pages";
    private record Session(UUID token,ItemStack original,InteractionHand hand,UUID state,BookContent book,long opened){}
    private static final Map<ServerPlayer,Session> SESSIONS=new WeakHashMap<>();
    private BlueprintBooks(){}
    public static void open(ServerPlayer player,ItemStack stack,InteractionHand hand,ItemBlueprint.Resolved selected){
        var book=selected.capabilities().book();if(book==null)return;
        List<String> pages=book.pages();String state=key(selected.stateId());
        if(book.editable()){
            var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(DATA);
            if(data.contains(state,Tag.TAG_LIST))try{
                var stored=data.getList(state,Tag.TAG_STRING);var lines=new ArrayList<String>();
                for(int i=0;i<stored.size();i++)lines.add(stored.getString(i));
                pages=new BookContent(lines,true).pages();
            }catch(IllegalArgumentException ignored){/* Invalid external NBT cannot become executable text. */}
        }
        UUID token=UUID.randomUUID();
        if(book.editable())SESSIONS.put(player,new Session(token,stack,hand,selected.stateId(),book,player.level().getGameTime()));else SESSIONS.remove(player);
        PacketDistributor.sendToPlayer(player,new BookOpenPayload(token,selected.name(),new BookContent(pages,book.editable())));
    }
    public static boolean save(ServerPlayer player,UUID token,List<String> pages){
        var session=SESSIONS.get(player);String failure=null;
        if(session==null||!session.token().equals(token))failure="书籍编辑会话已失效，请重新右键打开";
        else if(!player.isAlive()||player.isSpectator()||player.getItemInHand(session.hand())!=session.original()||session.original().getCount()!=1)failure="原书籍已离手或不再是单件，未保存";
        else if(player.level().getGameTime()-session.opened()>24000)failure="编辑时间过长，请重新打开书籍";
        else {
            var definition=BlueprintItem.definition(session.original(),player.level()).orElse(null);
            var selected=definition==null?null:definition.resolve(new BlueprintContext(session.original(),player.level(),player));
            if(selected==null||!Objects.equals(selected.stateId(),session.state())||!Objects.equals(selected.capabilities().book(),session.book())||!session.book().editable())failure="书籍阶段或编辑权限已经改变，未保存";
        }
        if(failure!=null){PacketDistributor.sendToPlayer(player,new BookSavedPayload(token,false,failure));return false;}
        final BookContent validated;
        try{validated=new BookContent(pages,true);}catch(IllegalArgumentException e){PacketDistributor.sendToPlayer(player,new BookSavedPayload(token,false,e.getMessage()));return false;}
        var content=new ListTag();validated.pages().forEach(p->content.add(StringTag.valueOf(p)));
        CustomData.update(DataComponents.CUSTOM_DATA,session.original(),data->{var books=data.getCompound(DATA);books.put(key(session.state()),content);data.put(DATA,books);});
        player.inventoryMenu.broadcastChanges();SESSIONS.remove(player);
        PacketDistributor.sendToPlayer(player,new BookSavedPayload(token,true,"书籍已保存"));return true;
    }
    private static String key(UUID state){return state==null?"default":state.toString();}
}

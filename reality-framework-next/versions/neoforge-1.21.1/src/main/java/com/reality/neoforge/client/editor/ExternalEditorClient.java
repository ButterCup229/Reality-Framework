package com.reality.neoforge.client.editor;

import com.reality.common.creator.editor.EditorLoopbackServer;
import com.reality.common.creator.editor.EditorOperation;
import com.reality.common.creator.editor.EditorReply;
import com.reality.common.creator.editor.EditorTransfer;

import com.google.gson.JsonParser;
import com.reality.neoforge.client.state.ClientCreatorPermissionState;
import com.reality.neoforge.network.creator.*;
import net.minecraft.client.Minecraft;
import net.minecraft.Util;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** All connection state belongs to the Minecraft client thread. HTTP workers only enqueue work. */
public final class ExternalEditorClient {
    private record Pending(CompletableFuture<String> result, EditorReply reply) {}
    private static final Map<UUID,Pending> pending=new HashMap<>();
    private static EditorLoopbackServer browser;
    private static Object connection;
    private static boolean opening;
    private static long session,openIntent;
    private static java.util.function.Consumer<java.net.URI> launchUri=uri->Util.getPlatform().openUri(uri);
    private static Boolean previousPauseOnLostFocus;
    private static com.google.gson.JsonObject nativeSelection;
    private static String status="创作内容在外部编辑器中编辑";
    public static String status(){return status;}
    public static boolean isOpen(){return browser!=null;}
    private static CompletableFuture<String> request(String method,String body,Object expectedConnection,long expectedSession) {
        var result=new CompletableFuture<String>();
        Minecraft.getInstance().execute(()->{
            try {
                var mc=Minecraft.getInstance();
                if(session!=expectedSession||mc.getConnection()==null||mc.getConnection()!=expectedConnection||!ClientCreatorPermissionState.getInstance().isCreator())
                    throw new IllegalStateException("游戏已断开或创作权限已失效，请从游戏重新打开编辑器");
                var operation = EditorOperation.fromGateway(method);
                if (operation == EditorOperation.CURRENT_CONTEXT) {
                    if (mc.level == null || mc.player == null) throw new IllegalStateException("尚未进入游戏世界");
                    var context = new com.google.gson.JsonObject();
                    context.addProperty("dimension", mc.level.dimension().location().toString());
                    if(nativeSelection!=null)context.add("nativeSelection",nativeSelection.deepCopy());
                    result.complete(context.toString());
                    return;
                }
                if(operation == EditorOperation.SKIN_PREVIEW){result.complete(EditorSkinPreview.json(body));return;}
                if(operation == EditorOperation.RENDER_PREVIEW){result.complete(EditorObjectPreview.json(body));return;}
                if(operation == EditorOperation.YSM_MODELS){result.complete(com.reality.neoforge.compat.ysm.YsmModelCatalog.json());return;}
                if(pending.size()>=4)throw new IllegalStateException("编辑器正在同步，请稍后重试");
                var action = ExternalEditorRequestPayload.Action.valueOf(operation.wireAction());
                long revision=0;byte[] data=new byte[0];
                if(operation.writes()){var json=JsonParser.parseString(body).getAsJsonObject();revision=operation == EditorOperation.MEDIA_UPLOAD?0:json.get("revision").getAsLong();data=(operation == EditorOperation.SAVE_DRAFT?json.get("state"):json).toString().getBytes(StandardCharsets.UTF_8);}
                var parts = EditorTransfer.split(data);
                UUID id = UUID.randomUUID();
                pending.put(id, new Pending(result, new EditorReply()));
                // Register cleanup before sending: a send/encoding failure must not
                // consume one of the four pending slots until the editor is closed.
                result.orTimeout(22, TimeUnit.SECONDS).whenComplete((v,e)->mc.execute(()->pending.remove(id)));
                for (int i = 0; i < parts.size(); i++)
                    PacketDistributor.sendToServer(new ExternalEditorRequestPayload(id, action, revision, i, parts.size(), parts.get(i)));
            }catch(Exception e){result.completeExceptionally(e);}
        });
        return result;
    }
    public static void open(){open(true);}
    /** Select on the authenticated server before opening the browser, so a
     * later cursor movement cannot silently change the object being edited. */
    public static void openNative(String target){
        openNative(target,true);
    }
    public static void openNative(String target,boolean launchBrowser){
        var mc=Minecraft.getInstance();Object expected=mc.getConnection();long generation=session,intent=++openIntent;
        var body=new com.google.gson.JsonObject();body.addProperty("revision",0);body.addProperty("kind","native");body.addProperty("operation","select");body.addProperty("target",target);
        if(target.equals("held"))body.addProperty("openBoard",true);
        request("PUT_INSTANCE",body.toString(),expected,generation).whenComplete((value,error)->mc.execute(()->{
            if(session!=generation||intent!=openIntent||mc.getConnection()!=expected)return;
            if(error!=null){status="实物绑定失败："+error.getMessage();if(mc.player!=null)mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(status),false);return;}
            nativeSelection=JsonParser.parseString(value).getAsJsonObject();showEditor(launchBrowser);
        }));
    }
    public static java.net.URI sessionUri(){
        if(browser==null)return null;
        var base=browser.uri();
        return base.resolve("/?entry="+openIntent+"#"+base.getRawFragment());
    }
    public static void open(boolean launchBrowser) {
        ++openIntent;
        nativeSelection=null;
        showEditor(launchBrowser);
    }
    private static void showEditor(boolean launchBrowser) {
        var mc=Minecraft.getInstance();
        if(mc.getConnection()==null||!ClientCreatorPermissionState.getInstance().isCreator()){status="当前服务器未授予创作权限";return;}
        if(browser!=null){if(launchBrowser)launchUri.accept(sessionUri());return;}
        if(opening)return;
        opening=true;status="正在向服务器确认创作权限…";
        Object expected=mc.getConnection();
        long expectedSession=session;
        request("GET","",expected,expectedSession).whenComplete((snapshot,error)->mc.execute(()->{
            if(session!=expectedSession)return;
            opening=false;
            if(mc.getConnection()!=expected)return;
            if(error!=null){status="无法打开："+error.getMessage();return;}
            try(var resource=ExternalEditorClient.class.getResourceAsStream("/assets/reality/editor/index.html")) {
                if(resource==null)throw new IllegalStateException("发行包缺少编辑器页面");
                connection=expected;
                browser=new EditorLoopbackServer(resource.readAllBytes(),(method,body)->request(method,body,expected,expectedSession));
                previousPauseOnLostFocus=mc.options.pauseOnLostFocus;
                mc.options.pauseOnLostFocus=false;
                status="编辑器已连接当前世界；保存的是草稿";
                if(launchBrowser)launchUri.accept(sessionUri());
            }catch(Exception e){status="无法打开："+e.getMessage();}
        }));
    }
    public static void receive(ExternalEditorReplyPayload p) {
        var wait=pending.get(p.id());if(wait==null)return;
        try {
            long now = System.nanoTime() / 1_000_000;
            wait.reply().accept(p.id(), p.success(), p.part(), p.total(), p.body(), now).ifPresent(reply -> {
                if (reply.success()) wait.result().complete(reply.body());
                else wait.result().completeExceptionally(new IllegalStateException(reply.body()));
            });
        }catch(Exception e){wait.result.completeExceptionally(e);}
    }
    public static void tick() {
        EditorSkinPreview.idle();EditorObjectPreview.idle();
        if(browser!=null&&(Minecraft.getInstance().getConnection()!=connection||!ClientCreatorPermissionState.getInstance().isCreator()))close();
    }
    public static void close() {
        nativeSelection=null;
        session++;
        EditorSkinPreview.clear();
        EditorObjectPreview.clear();
        if(browser!=null)browser.close();browser=null;connection=null;opening=false;
        if(previousPauseOnLostFocus!=null){Minecraft.getInstance().options.pauseOnLostFocus=previousPauseOnLostFocus;previousPauseOnLostFocus=null;}
        var waits=List.copyOf(pending.values());pending.clear();
        waits.forEach(p->p.result.completeExceptionally(new IllegalStateException("编辑会话已关闭，请回到游戏重新打开")));
        status="编辑会话已关闭；已保存的世界草稿保留";
    }
}

package com.reality.neoforge.creator.editor;

import com.reality.common.creator.authoring.ExternalBoardComponents;
import com.reality.common.creator.editor.EditorTransfer;
import com.reality.common.creator.editor.EditorTransfers;
import com.reality.common.creator.editor.ExternalEditorBackupStore;
import com.reality.common.creator.editor.ExternalEditorDraftStore;
import com.reality.common.creator.rule.ExternalRulePublication;
import com.reality.neoforge.creator.building.BuildingSceneService;
import com.reality.neoforge.creator.content.ExternalBlockInstanceEditor;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityInstanceEditor;
import com.reality.neoforge.creator.content.ExternalItemInstanceEditor;
import com.reality.neoforge.creator.media.MediaPublication;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.trigger.TriggerQuotaService;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Uses the existing authenticated Minecraft connection; never exposes a server HTTP port. */
@net.neoforged.fml.common.EventBusSubscriber(modid="reality")
public final class ExternalEditorService {
    private static final Gson JSON = new Gson();
    private static MinecraftServer server;
    private static ExternalEditorDraftStore store;
    // 索引同时绑定 store 实例和 revision；不同世界恰好具有相同 revision 时也不能复用上一世界索引。
    private static ExternalEditorDraftStore indexedStore;
    private static long indexedRevision=-1;
    private static Map<UUID,String> contentBoards=Map.of();
    static String contentBoard(UUID template){
        if(store==null)return null;
        if(indexedStore!=store||indexedRevision!=store.revision()){
            var found=new HashMap<UUID,String>();var document=store.snapshot().state();
            if(document!=null)try{for(var raw:document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){
                String id=raw.getAsJsonObject().get("id").getAsString();try{found.put(CreatorWorkbenchService.contentId(id),id);}catch(IllegalArgumentException ignored){}
            }}catch(RuntimeException ignored){}
            contentBoards=Map.copyOf(found);indexedStore=store;indexedRevision=store.revision();
        }return contentBoards.get(template);
    }
    private static ExternalEditorBackupStore backups;
    private static final EditorTransfers<ExternalEditorRequestPayload.Action> uploads = new EditorTransfers<>(8);
    private static final EditorTransfers<ExternalEditorRequestPayload.Action> instanceUploads = new EditorTransfers<>(8);
    private static final EditorTransfers.Messages DRAFT_TRANSFER = new EditorTransfers.Messages(
            "上一份草稿正在传输，请稍后重试", "同时保存人数较多，请稍后重试", "草稿传输已过期，请重新保存");
    private static final EditorTransfers.Messages INSTANCE_TRANSFER = new EditorTransfers.Messages(
            "已有实例请求正在传输，请等待回执", "已有实例请求正在传输，请等待回执", "实例请求已过期，请重新读取目标");
    private static final EditorTransfers.Messages MEDIA_TRANSFER = new EditorTransfers.Messages(
            "已有请求在传输", "已有请求在传输", "媒体请求已过期");
    private static final Map<UUID,Boolean> permissions = new HashMap<>();
    private record Receipt(String board,ExternalEditorRequestPayload.Action action,String operation,JsonObject result) {}
    private static final Map<String,Receipt> deliveries=new HashMap<>();
    private record PendingPublication(String board,ExternalEditorRequestPayload.Action action,String operation,long revision,Set<UUID> replies){}
    private static final Map<String,PendingPublication> publishing=new HashMap<>();
    public static void start(MinecraftServer current, Path data) {
        stop(); server=current;
        BuildingSceneService.startAsync(current,data);
        TriggerQuotaService.start(current,data);
        try { store=new ExternalEditorDraftStore(data); }
        catch(Exception e){RealityMod.LOGGER.error("External editor draft unavailable; original file preserved",e);}
        try { backups=new ExternalEditorBackupStore(data.toAbsolutePath().normalize().getParent()); }
        catch(Exception e){RealityMod.LOGGER.error("External editor backups unavailable; original files preserved",e);}
    }
    public static void stop(){
        com.reality.neoforge.creator.content.NativeObjectBindings.clear();
        TriggerQuotaService.stop();
        BuildingSceneService.stop();
        server=null;store=null;backups=null;
        indexedStore=null;indexedRevision=-1;contentBoards=Map.of();
        uploads.clear();instanceUploads.clear();permissions.clear();deliveries.clear();publishing.clear();
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event){
        uploads.remove(event.getEntity().getUUID());instanceUploads.remove(event.getEntity().getUUID());permissions.remove(event.getEntity().getUUID());
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        if(server!=event.getServer()||server.getTickCount()%20!=0)return;
        for(var player:server.getPlayerList().getPlayers()){
            boolean allowed=player.hasPermissions(2);
            if(!Objects.equals(permissions.put(player.getUUID(),allowed),allowed))
                com.reality.neoforge.network.NeoForgeNetworkHandler.sendCreatorPermission(player,allowed);
        }
        long now=System.nanoTime()/1_000_000;
        uploads.expire(now);
        instanceUploads.expire(now);
    }
    public static void handle(ServerPlayer player, ExternalEditorRequestPayload p) {
        try {
            // Recheck on every chunk and read, including after an OP is revoked.
            if (!player.hasPermissions(2)) throw new IllegalStateException("没有创作权限，无法读取或保存世界草稿");
            if(p.action()==ExternalEditorRequestPayload.Action.READ_DIAGNOSTICS){
                if(p.part()!=0||p.total()!=1||p.body().length!=0)throw new IllegalArgumentException("无效只读诊断请求");
                reply(player,p.id(),true,diagnostics(player).toString());return;
            }
            if(p.action()==ExternalEditorRequestPayload.Action.ABANDON_WAIT){
                if(p.part()!=0||p.total()!=1||p.body().length>2048)throw new IllegalArgumentException("无效等待处置请求");
                if(server==null||server!=player.getServer())throw new IllegalStateException("世界连接已失效");
                var body=com.google.gson.JsonParser.parseString(new String(p.body(),StandardCharsets.UTF_8)).getAsJsonObject();
                if(!Set.of("revision","task","token","reason","confirm").containsAll(body.keySet())||!body.has("confirm")||!body.get("confirm").getAsBoolean())throw new IllegalArgumentException("需要明确确认放弃本次整个等待，不重放、不退款");
                var result=com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.abandon(player,UUID.fromString(body.get("task").getAsString()),body.get("token").getAsString(),body.get("reason").getAsString());
                reply(player,p.id(),true,JSON.toJson(result));return;
            }
            if (server != player.getServer() || store == null) throw new IllegalStateException("世界草稿未就绪或文件损坏，请检查服务端日志");
            if(p.action()==ExternalEditorRequestPayload.Action.DRAFT_BACKUPS){
                if(p.part()!=0||p.total()!=1||p.body().length>2048)throw new IllegalArgumentException("无效备份请求");
                if(backups==null)throw new IllegalStateException("备份目录不可用，请检查服务端日志");
                var body=JsonParser.parseString(new String(p.body(),StandardCharsets.UTF_8)).getAsJsonObject();
                if(!Set.of("operation","revision","backupId").containsAll(body.keySet()))throw new IllegalArgumentException("无效备份字段");
                var result=new JsonObject();
                switch(body.get("operation").getAsString()){
                    case "list"->result.add("entries",JSON.toJsonTree(backups.list()));
                    case "read"->result.add("backup",JSON.toJsonTree(backups.read(body.get("backupId").getAsString())));
                    case "create"->{
                        if(p.revision()!=store.revision())throw new IllegalStateException("草稿已变化，请刷新核对后再备份");
                        result.add("entry",JSON.toJsonTree(backups.create(store.snapshot())));
                    }
                    default->throw new IllegalArgumentException("未知备份操作");
                }
                reply(player,p.id(),true,result.toString());return;
            }
            long now=System.nanoTime()/1_000_000;
            uploads.expire(now);
            instanceUploads.expire(now);
            if(p.action()==ExternalEditorRequestPayload.Action.MEDIA_UPLOAD){
                var complete = instanceUploads.accept(player.getUUID(), p.action(), p.id(), p.revision(),
                        p.part(), p.total(), p.body(), now, MEDIA_TRANSFER);
                if(complete.isPresent()){var body=JsonParser.parseString(new String(complete.get(),StandardCharsets.UTF_8)).getAsJsonObject();reply(player,p.id(),true,MediaPublication.upload(player,body).toString());}return;
            }
            if(p.action()==ExternalEditorRequestPayload.Action.INSTANCE_CONTENT){
                var complete = instanceUploads.accept(player.getUUID(), p.action(), p.id(), p.revision(),
                        p.part(), p.total(), p.body(), now, INSTANCE_TRANSFER);
                if(complete.isPresent()){
                    var body=JsonParser.parseString(new String(complete.get(),StandardCharsets.UTF_8)).getAsJsonObject();
                    String kind=body.has("kind")?body.get("kind").getAsString():"block";
                    if(kind.equals("native")&&"select".equals(com.reality.common.creator.graph.DraftFields.text(body,"operation",""))&&"held".equals(com.reality.common.creator.graph.DraftFields.text(body,"target",""))&&body.has("openBoard")&&body.get("openBoard").getAsBoolean()){
                        reply(player,p.id(),true,ExternalItemInstanceEditor.openHeld(player).toString());return;
                    }
                    if(kind.equals("native")){reply(player,p.id(),true,com.reality.neoforge.creator.content.NativeObjectBindings.execute(player,body).toString());return;}
                    if(kind.equals("building")){
                        String operation=body.get("operation").getAsString();
                        boolean needsDraft = !Set.of("read","locate","stop","original","resume","preview_stop","delete","withdraw","enable","restore").contains(operation);
                        if(needsDraft && store.revision()!=p.revision())throw new IllegalStateException("草稿已变化，先等待自动保存完成");
                        // Polls and in-game controls read the building store. Copy an authoring snapshot only for commands that consume it.
                        var draft = needsDraft ? store.snapshot().state() : null;
                        var owner=server;BuildingSceneService.executeAsync(player,body,draft).whenComplete((result,error)->{
                            if(server!=owner||player.getServer()!=owner||player.hasDisconnected())return;
                            reply(player,p.id(),error==null,error==null?result.toString():Objects.toString(error.getMessage(),"建筑操作失败，请重新读取记录确认"));
                        });return;
                    }
                    {
                        var acceptedServer=server;var acceptedStore=store;var snapshot=store.snapshot();
                        java.util.function.BooleanSupplier current=()->server==acceptedServer&&store==acceptedStore&&store.revision()==snapshot.revision();
                        var operation=switch(kind){case "item"->ExternalItemInstanceEditor.executeAsync(player,body,snapshot.state(),current);case "block"->ExternalBlockInstanceEditor.executeAsync(player,body,snapshot.state(),current);case "entity"->ExternalEntityInstanceEditor.executeAsync(player,body,snapshot.state(),current);default->throw new IllegalArgumentException("未知实例类型");};
                        operation.whenComplete((result,error)->{
                            Runnable finish=()->{
                                if(server!=acceptedServer||store!=acceptedStore||acceptedServer.getPlayerList().getPlayer(player.getUUID())!=player)return;
                                Throwable cause=error;while(cause!=null&&cause.getCause()!=null)cause=cause.getCause();
                                reply(player,p.id(),error==null,error==null?result.toString():Objects.toString(cause.getMessage(),"单件检查失败，原件配置保留"));
                            };
                            if(acceptedServer.isSameThread())finish.run();else acceptedServer.execute(finish);
                        });return;
                    }
                }return;
            }
            if(p.action()==ExternalEditorRequestPayload.Action.LIVE_VARIABLES){
                if(p.part()!=0||p.total()!=1)throw new IllegalArgumentException("无效数值请求");
                var body=JsonParser.parseString(new String(p.body(),StandardCharsets.UTF_8)).getAsJsonObject();var snapshot=store.snapshot();
                if(!body.get("operation").getAsString().equals("read")&&(snapshot.state()==null||snapshot.revision()!=p.revision()))throw new IllegalStateException("草稿已变化，请保存后重试");
                reply(player,p.id(),true,ExternalVariableService.execute(player,snapshot.state(),body).toString());return;
            }
            if(p.action()==ExternalEditorRequestPayload.Action.GIVE_CONTENT||p.action()==ExternalEditorRequestPayload.Action.PUBLISH_CONTENT){
                if(p.part()!=0||p.total()!=1)throw new IllegalArgumentException("无效发布或给予请求");
                var body=JsonParser.parseString(new String(p.body(),StandardCharsets.UTF_8)).getAsJsonObject();
                String authoredBoard=body.get("boardId").getAsString();
                String entryId=body.has("entryId")?body.get("entryId").getAsString():null;
                String requestBoard=JSON.toJson(List.of(authoredBoard,Objects.toString(entryId,"")));
                UUID request=UUID.fromString(body.get("requestId").getAsString());
                String operation=p.action()==ExternalEditorRequestPayload.Action.GIVE_CONTENT?"give":body.has("operation")?body.get("operation").getAsString():"apply";
                if(!Set.of("apply","reload","withdraw","give").contains(operation))throw new IllegalArgumentException("未知应用操作");
                String key=player.getUUID()+":"+request;var previous=deliveries.get(key);
                if(previous!=null){if(!previous.board().equals(requestBoard)||previous.action()!=p.action()||!previous.operation().equals(operation))throw new IllegalArgumentException("请求身份被重复用于其他内容或操作，请重新发起请求");reply(player,p.id(),true,previous.result().toString());return;}
                var pending=publishing.get(key);
                if(pending!=null){
                    if(!pending.board().equals(requestBoard)||pending.action()!=p.action()||!pending.operation().equals(operation)||pending.revision()!=p.revision())throw new IllegalArgumentException("检查中的请求身份被用于其他内容或版本");
                    if(pending.replies().size()>=16&&!pending.replies().contains(p.id()))throw new IllegalStateException("重复回执请求过多，请等待已有请求");
                    pending.replies().add(p.id());return;
                }
                if(deliveries.size()+publishing.size()>=8192)throw new IllegalStateException("本次服务器会话发布或给予次数已达容量");
                var snapshot=store.snapshot();
                var selection=entryId==null?null:ExternalBoardComponents.select(snapshot.state(),authoredBoard,entryId);
                String board=selection==null?authoredBoard:selection.boardId();
                var authoredState=selection==null?snapshot.state():selection.state();
                if(operation.equals("withdraw")||operation.equals("give")){
                    var result=operation.equals("give")?ExternalContentDelivery.giveApplied(player,board):ExternalRuleService.applied(board)?ExternalRuleService.withdraw(player,board):CreatorWorkbenchService.withdrawContent(player,board);
                    deliveries.put(key,new Receipt(requestBoard,p.action(),operation,result));reply(player,p.id(),true,result.toString());return;
                }
                if(snapshot.state()==null||snapshot.revision()!=p.revision())throw new IllegalStateException("世界草稿已变化，请保存并检查最新内容后重试");
                JsonObject authored=null;for(var value:authoredState.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"))if(board.equals(value.getAsJsonObject().get("id").getAsString()))authored=value.getAsJsonObject();
                boolean rule=authored!=null&&java.util.stream.StreamSupport.stream(authored.getAsJsonArray("nodes").spliterator(),false).anyMatch(n->{var object=n.getAsJsonObject();return object.has("type")&&object.get("type").getAsString().equals("object")&&object.has("kind")&&Set.of("world","player").contains(object.get("kind").getAsString());});
                boolean applied=rule?ExternalRuleService.applied(board):CreatorWorkbenchService.contentApplied(board);
                if(operation.equals("reload")&&!applied)throw new IllegalStateException("尚未应用，请先应用到游戏");
                if(operation.equals("apply")&&applied)throw new IllegalStateException("已经应用；请用 Reload 更新运行版本，或撤销应用");
                {
                    if(publishing.size()>=16)throw new IllegalStateException("正在检查的内容较多，请稍后发布");
                    var acceptedServer=server;var acceptedStore=store;
                    long acceptedControls=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong();
                    boolean boardEnabled=com.reality.neoforge.creator.rule.BoardRuleControls.running(server,snapshot.state(),authoredBoard);
                    var requestState=new PendingPublication(requestBoard,p.action(),operation,p.revision(),new LinkedHashSet<>(List.of(p.id())));publishing.put(key,requestState);
                    java.util.function.BooleanSupplier draftCurrent=()->server==acceptedServer&&store==acceptedStore&&store.revision()==p.revision()&&CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong()==acceptedControls;
                    var future=rule?ExternalRuleService.uploadAsync(player,authoredState,board,draftCurrent,boardEnabled)
                        :ExternalContentDelivery.publishAsync(player,authoredState,board,false,draftCurrent).thenApply(receipt->{
                            var item=CreatorWorkbenchService.storedItem(board).orElse(null);var entity=CreatorWorkbenchService.storedEntity(board).orElse(null);
                            try{CreatorWorkbenchService.appliedContent(player,board,item!=null?"item":"entity",item!=null?item.name():entity.name(),operation.equals("reload"),boardEnabled);}catch(java.io.IOException error){throw new IllegalStateException("模板已保存，但应用状态未确认，请读取状态核对",error);}
                            receipt.addProperty("message",operation.equals("reload")?"已 Reload：运行版本已更新，沿用画板开启状态，实物和自身数据保留":"已应用到游戏；"+(boardEnabled?"沿用画板开启状态。":"当前画板关闭，可随时热启动。")+"生成使用已应用版本，不会带入新的草稿修改");return receipt;
                        });
                    future.whenComplete((result,error)->{
                            Runnable finish=()->{
                                if(server!=acceptedServer||store!=acceptedStore||publishing.get(key)!=requestState)return;
                                publishing.remove(key);
                                if(error==null)deliveries.put(key,new Receipt(requestBoard,p.action(),operation,result));
                                Throwable cause=error;while(cause!=null&&cause.getCause()!=null)cause=cause.getCause();
                                String message=error==null?result.toString():Objects.toString(cause.getMessage(),"代码检查或内容发布失败，旧内容保留");
                                for(UUID replyId:requestState.replies())reply(player,replyId,error==null,message);
                            };
                            if(acceptedServer.isSameThread())finish.run();else acceptedServer.execute(finish);
                        });return;
                }
            }
            if(p.action()==ExternalEditorRequestPayload.Action.LIST_RULES || p.action()==ExternalEditorRequestPayload.Action.SET_RULE_ENABLED){
                if(p.part()!=0||p.total()!=1)throw new IllegalArgumentException("规则开关请求无效");
                if(p.action()==ExternalEditorRequestPayload.Action.SET_RULE_ENABLED){
                    var body=JsonParser.parseString(new String(p.body(),StandardCharsets.UTF_8)).getAsJsonObject();
                    if(body.has("boardId"))com.reality.neoforge.creator.rule.BoardRuleControls.setEnabled(server,store.snapshot().state(),body.get("boardId").getAsString(),body.get("enabled").getAsBoolean(),p.revision());
                    else CreatorWorkbenchService.setRuleEnabled(server,body.get("id").getAsString(),body.get("enabled").getAsBoolean(),p.revision());
                }
                var catalog=CreatorWorkbenchService.ruleStatus(server);
                com.reality.common.creator.rule.ExternalRulePublication.attachBoardIds(catalog,store.snapshot().state());
                reply(player,p.id(),true,catalog.toString());return;
            }
            if (p.action()==ExternalEditorRequestPayload.Action.READ_DRAFT) {
                if(p.part()!=0||p.total()!=1||p.body().length!=0)throw new IllegalArgumentException("无效读取请求");
                reply(player,p.id(),true,JSON.toJson(store.snapshot())); return;
            }
            if(p.action()!=ExternalEditorRequestPayload.Action.SAVE_DRAFT)throw new IllegalArgumentException("未知草稿操作");
            var complete = uploads.accept(player.getUUID(), p.action(), p.id(), p.revision(),
                    p.part(), p.total(), p.body(), now, DRAFT_TRANSFER);
            if(complete.isPresent()) {
                JsonObject state=JsonParser.parseString(new String(complete.get(),StandardCharsets.UTF_8)).getAsJsonObject();
                var saved=store.save(p.revision(),state);
                var receipt=new JsonObject();receipt.addProperty("revision",saved.revision());receipt.add("buildingNotices",BuildingSceneService.draftSaved(player,saved.state()));
                reply(player,p.id(),true,receipt.toString());
            }
        } catch(Exception e) {
            uploads.remove(player.getUUID());
            instanceUploads.remove(player.getUUID());
            reply(player,p.id(),false,Objects.toString(e.getMessage(),"草稿请求失败"));
        }
    }
    public static JsonObject diagnostics(ServerPlayer player){
        if(!player.hasPermissions(2))throw new IllegalStateException("没有创作权限，无法读取运行诊断");
        if(server==null||server!=player.getServer())throw new IllegalStateException("世界诊断未就绪或连接已失效");
        var snapshot=JSON.toJsonTree(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.diagnostics(server)).getAsJsonObject();
        for(var raw:snapshot.getAsJsonArray("rows")){var row=raw.getAsJsonObject();com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.recovery(server,UUID.fromString(row.get("id").getAsString())).ifPresent(recovery->{row.addProperty("recoveryToken",recovery.token());row.addProperty("groupBranches",recovery.branches());});}
        return snapshot;
    }
    private static void reply(ServerPlayer player, UUID id, boolean ok, String body) {
        var parts=EditorTransfer.split(body.getBytes(StandardCharsets.UTF_8));
        for(int i=0;i<parts.size();i++)PacketDistributor.sendToPlayer(player,new ExternalEditorReplyPayload(id,ok,i,parts.size(),parts.get(i)));
    }
}

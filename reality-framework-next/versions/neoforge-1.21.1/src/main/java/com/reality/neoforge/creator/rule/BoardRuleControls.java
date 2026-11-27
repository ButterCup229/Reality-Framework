package com.reality.neoforge.creator.rule;

import com.google.gson.JsonObject;
import com.reality.common.creator.rule.ExternalRulePublication;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.server.MinecraftServer;
import java.io.IOException;
import java.util.*;

/** Server-thread controls for an authored board, including all disconnected applied components.
 * The server derives membership from its draft/catalog; the browser cannot supply an arbitrary ID list. */
public final class BoardRuleControls {
    private BoardRuleControls() {}
    private static List<JsonObject> rows(MinecraftServer server,JsonObject state,String board) {
        UUID.fromString(board);
        var catalog=CreatorWorkbenchService.ruleStatus(server);
        ExternalRulePublication.attachBoardIds(catalog,state);
        return catalog.getAsJsonArray("rules").asList().stream().map(row -> row.getAsJsonObject())
                .filter(row -> {
                    // Older catalog entries can outlive their authoring board. Gson retains
                    // their absent ownership as JsonNull, so has("boardId") alone is insufficient.
                    var owner = row.get("boardId");
                    return owner != null && !owner.isJsonNull()
                            && board.equals(owner.getAsString())
                            && (!row.has("applied") || row.get("applied").getAsBoolean());
                }).toList();
    }
    /** A new component joins a running board. Never infer game state from the draft's enabled field. */
    public static boolean running(MinecraftServer server,JsonObject state,String board) {
        return rows(server,state,board).stream().anyMatch(r->r.get("enabled").getAsBoolean());
    }
    public static void setEnabled(MinecraftServer server,JsonObject state,String board,boolean enabled,long revision)throws IOException {
        if(revision!=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong())throw new IllegalStateException("规则状态已变化，请刷新后重试");
        var selected=rows(server,state,board);
        if(selected.isEmpty())throw new IllegalStateException("画板尚未应用到游戏");
        var content=new LinkedHashMap<UUID,Boolean>();var external=new LinkedHashMap<UUID,Boolean>();
        var oldContent=new LinkedHashMap<UUID,Boolean>();var oldExternal=new LinkedHashMap<UUID,Boolean>();
        for(var row:selected){
            String identity=row.get("id").getAsString();boolean old=row.get("enabled").getAsBoolean();
            if(identity.startsWith("content:")){var id=UUID.fromString(identity.substring(8));content.put(id,enabled);oldContent.put(id,old);}
            else if(identity.startsWith("external:")){var id=UUID.fromString(identity.substring(9));external.put(id,enabled);oldExternal.put(id,old);}
            else throw new IllegalArgumentException("画板含不支持的规则身份，未修改");
        }
        // Each catalog is written once. If the second write fails, restore prior switches.
        // Restoring never rewinds generations or revives cancelled effects/async work.
        try {
            if(!external.isEmpty())ExternalRuleService.setEnabled(external);
            if(!content.isEmpty())CreatorWorkbenchService.setContentEnabled(server,content);
        } catch(IOException|RuntimeException failure) {
            boolean restored=true;
            try {if(!content.isEmpty())CreatorWorkbenchService.setContentEnabled(server,oldContent);}catch(Exception rollback){failure.addSuppressed(rollback);restored=false;}
            try {if(!external.isEmpty())ExternalRuleService.setEnabled(oldExternal);}catch(Exception rollback){failure.addSuppressed(rollback);restored=false;}
            throw new IOException(restored?"整张画板启停失败，已保留原开关状态；请重试":"整张画板启停失败且未能全部恢复，请刷新检查状态",failure);
        }
    }
}

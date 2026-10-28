package com.reality.neoforge.client.state;

import com.reality.neoforge.network.editor.ClientboundEntityEditorResultPayload;
import java.util.*;

/** Small bounded mailbox, keyed by request rather than whichever screen happens to be open. */
public final class ClientEntityEditorReplies {
    private static final Map<UUID, ClientboundEntityEditorResultPayload> REPLIES = new LinkedHashMap<>();
    public static void put(ClientboundEntityEditorResultPayload reply) {
        REPLIES.put(reply.requestId(), reply);
        while (REPLIES.size() > 16) REPLIES.remove(REPLIES.keySet().iterator().next());
    }
    public static ClientboundEntityEditorResultPayload take(UUID request) { return REPLIES.remove(request); }
    public static void clear() { REPLIES.clear(); }
}

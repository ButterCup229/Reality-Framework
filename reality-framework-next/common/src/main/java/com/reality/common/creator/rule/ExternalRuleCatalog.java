package com.reality.common.creator.rule;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Read-only catalog queries shared by the editor and rule controls. No runtime state or caches. */
public final class ExternalRuleCatalog {
    private ExternalRuleCatalog() {}

    public static JsonArray rows(ExternalRuleStore.Catalog catalog) {
        var rows = new JsonArray();
        if (catalog == null) return rows;
        var ids = new HashSet<UUID>();
        for (var rule : catalog.rules()) {
            ids.add(rule.id());
            rows.add(row(rule.id(), rule.name(), rule.enabled()));
        }
        for (var view : catalog.views()) {
            if (ids.add(view.id())) rows.add(row(view.id(), view.name(), view.enabled()));
        }
        for (var behavior : catalog.behaviors()) {
            if (ids.add(behavior.id())) rows.add(row(behavior.id(), behavior.name(), behavior.enabled()));
        }
        for (var inventory : catalog.inventories()) {
            rows.add(row(inventory.id(), inventory.name(), inventory.enabled()));
        }
        return rows;
    }

    private static JsonObject row(UUID id, String name, boolean enabled) {
        var row = new JsonObject();
        row.addProperty("id", "external:" + id);
        row.addProperty("name", name);
        row.addProperty("enabled", enabled);
        return row;
    }

    /** An external: prefix routes to this catalog even when its identity no longer exists. */
    public static boolean owns(ExternalRuleStore.Catalog catalog, String identity) {
        return catalog != null && (identity.startsWith("external:")
                || catalog.rules().stream().anyMatch(r -> r.name().equals(identity))
                || catalog.views().stream().anyMatch(r -> r.name().equals(identity))
                || catalog.behaviors().stream().anyMatch(r -> r.name().equals(identity))
                || catalog.inventories().stream().anyMatch(r -> r.name().equals(identity)));
    }

    /** Selects one logical rule, retaining all of its typed parts; never toggles or saves it. */
    public static Selection select(ExternalRuleStore.Catalog catalog, String identity) {
        var rules = catalog.rules().stream().filter(r -> matches(r.id(), r.name(), identity)).toList();
        var views = catalog.views().stream().filter(r -> matches(r.id(), r.name(), identity)).toList();
        var behaviors = catalog.behaviors().stream().filter(r -> matches(r.id(), r.name(), identity)).toList();
        var inventories = catalog.inventories().stream().filter(r -> matches(r.id(), r.name(), identity)).toList();
        var identities = new HashSet<UUID>();
        rules.forEach(r -> identities.add(r.id()));
        views.forEach(r -> identities.add(r.id()));
        behaviors.forEach(r -> identities.add(r.id()));
        inventories.forEach(r -> identities.add(r.id()));
        if (identities.size() != 1) throw new IllegalArgumentException("规则不存在或重名，请使用 ID");
        return new Selection(rules, views, behaviors, inventories);
    }

    private static boolean matches(UUID id, String name, String identity) {
        return ("external:" + id).equals(identity) || name.equals(identity);
    }

    public record Selection(List<ExternalRule> rules, List<CanvasPlayerView> views,
                            List<CanvasPlayerBehavior> behaviors, List<CanvasPlayerInventory> inventories) {
        public Selection {
            rules = List.copyOf(rules);
            views = List.copyOf(views);
            behaviors = List.copyOf(behaviors);
            inventories = List.copyOf(inventories);
        }
    }
}

package com.reality.neoforge.command;

import com.reality.common.editor.variable.VariableEditorService;
import com.reality.neoforge.RealityMod;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Composition root only; each domain owns its command tree and operations. */
public final class RealityServerCommands {
    private RealityServerCommands() {}

    public static void register(RegisterCommandsEvent event) {
        var dispatcher = event.getDispatcher();
        CreatorRuleCommands.register(dispatcher);
        CreatorScriptCommands.register(dispatcher);
        dispatcher.register(Commands.literal("reality")
                .requires(source -> source.hasPermission(VariableEditorService.CREATOR_PERMISSION_LEVEL))
                .then(VariableCommands.tree())
                .then(ValueMutationCommands.tree())
                .then(EffectResetCommands.tree())
                .then(ItemCommands.tree())
                .then(RulesetCommands.tree())
                .then(ObjectCommands.tree())
                .then(ContainerCommands.tree())
                .then(ResourceCommands.tree())
                .then(DiagnosticCommands.tree())
                .then(CreatorToolCommands.tree()));
        RealityMod.LOGGER.info("[RealityFramework] Registered /reality domain commands");
    }
}

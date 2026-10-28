package com.reality.neoforge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** Creator-only diagnostics and explicit recovery; no script text, snapshots, or replay. */
public final class CreatorScriptCommands {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("reality").requires(source -> source.hasPermission(2))
            .then(Commands.literal("script")
                .then(Commands.literal("status").executes(context -> {
                    var source=context.getSource();
                    try {
                        var status=ExternalJavaScriptRuntime.status(source.getServer());
                        var worker=status.has("worker")?status.getAsJsonObject("worker"):null;
                        String state=worker!=null&&worker.has("failure")&&!worker.get("failure").isJsonNull()?"blocked":status.get("phase").getAsString();
                        String phase=switch(state){
                            case "lazy" -> "尚未使用";case "loading" -> "准备运行环境";case "ready" -> "已就绪";
                            case "blocked" -> "故障停止，需检查后手动重启";case "unavailable" -> "运行环境不可用";case "closed" -> "已关闭";default -> state;
                        };
                        source.sendSuccess(() -> Component.literal("高级卡："+phase+"；等待 "+status.get("pending")+"，成功 "+status.get("committed")+"，拒绝 "+status.get("rejected")),false);
                        String error=status.get("lastError").getAsString();
                        if(!error.isBlank())source.sendSuccess(()->Component.literal("最近诊断："+error),false);
                        return 1;
                    } catch(Exception error) {
                        source.sendFailure(Component.literal("无法读取高级卡状态："+error.getMessage()));return 0;
                    }
                }))
                .then(Commands.literal("restart").executes(context -> {
                    var source=context.getSource();
                    try {
                        ExternalJavaScriptRuntime.restart(source.getServer());
                        source.sendSuccess(() -> Component.literal("高级卡工作进程已重置；之前失败或取消的效果不会自动重放。可用 /reality script status 查看状态。"),true);
                        return 1;
                    } catch(Exception error) {
                        source.sendFailure(Component.literal("高级卡重启失败："+error.getMessage()));return 0;
                    }
                }))));
    }
    private CreatorScriptCommands() {}
}

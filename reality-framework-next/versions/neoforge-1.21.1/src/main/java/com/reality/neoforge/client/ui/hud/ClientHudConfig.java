package com.reality.neoforge.client.ui.hud;

import com.reality.core.id.VariableId;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.nio.file.*;
import java.io.IOException;

/**
 * Client-side configuration managing which variables are pinned and rendered on the in-game HUD.
 * Starts without pins; creators/players choose their own custom variables.
 */
public class ClientHudConfig {

    private static final ClientHudConfig INSTANCE = new ClientHudConfig();

    private final Set<VariableId> pinnedVariables = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<String> pinnedBudgets = new LinkedHashSet<>();
    private Path file;
    private boolean readOnly;
    private byte[] legacyBytes;
    private record Saved(int format,List<String> pinned,List<String> budgets) {
        Saved {
            if(format<1||format>2||pinned==null||pinned.size()>1024||format<2&&budgets!=null)throw new IllegalArgumentException("HUD 设置版本或容量无效");
            pinned=List.copyOf(pinned);pinned.forEach(VariableId::parse);
            budgets=budgets==null?List.of():List.copyOf(budgets);
            if(budgets.size()>1024)throw new IllegalArgumentException("储量固定超过容量");
            budgets.forEach(com.reality.core.creator.trigger.CanvasBudgetDisplay.Key::fromPin);
        }
    }
    /** Local display preferences only: no player values and no server data are stored here. */
    public synchronized void load(Path path) throws IOException {
        file=path.toAbsolutePath().normalize();readOnly=false;legacyBytes=null;
        try {
            if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return;
            if(Files.isSymbolicLink(file)||!Files.isRegularFile(file)||Files.size(file)>128_000)throw new IOException("HUD 设置文件不可读取");
            var saved=Objects.requireNonNull(new com.google.gson.Gson().fromJson(Files.readString(file),Saved.class));
            if(saved.format()==1)legacyBytes=Files.readAllBytes(file);
            var next=new LinkedHashSet<VariableId>();saved.pinned().forEach(id->next.add(VariableId.parse(id)));
            pinnedVariables.clear();pinnedVariables.addAll(next);pinnedBudgets.clear();pinnedBudgets.addAll(saved.budgets());
        }catch(IOException|RuntimeException e){readOnly=true;throw new IOException("HUD 设置损坏，原文件已保留",e);}
    }
    private void replace(Set<VariableId> next) {replace(next,pinnedBudgets);}
    private void replace(Set<VariableId> next,Set<String> budgetPins) {
        if(readOnly)throw new IllegalStateException("HUD 设置文件不可写，原文件已保留，请查看客户端日志");
        var saved=new Saved(2,next.stream().map(VariableId::toString).toList(),List.copyOf(budgetPins));
        byte[] encoded=new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(saved).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if(encoded.length>128_000)throw new IllegalArgumentException("固定设置超过本地文件容量，请先取消部分固定；原选择保留");
        if(file!=null) {
            Path tmp=null;
            try {
                if(Files.isSymbolicLink(file))throw new IOException("HUD 设置路径不可为符号链接");
                Files.createDirectories(file.getParent());backupLegacy();tmp=Files.createTempFile(file.getParent(),"reality-hud-",".tmp");
                Files.write(tmp,encoded);
                try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
                legacyBytes=null;
            }catch(IOException e){throw new IllegalStateException("HUD 显示设置保存失败，未改变原选择",e);}
            finally{if(tmp!=null)try{Files.deleteIfExists(tmp);}catch(IOException ignored){}}
        }
        pinnedVariables.clear();pinnedVariables.addAll(next);pinnedBudgets.clear();pinnedBudgets.addAll(saved.budgets());
    }
    private void backupLegacy()throws IOException{
        if(legacyBytes==null)return;
        if(!java.util.Arrays.equals(Files.readAllBytes(file),legacyBytes))throw new IOException("旧 HUD 设置被外部修改，未覆盖");
        var backup=file.resolveSibling(file.getFileName()+".format-1.backup");
        if(Files.exists(backup,LinkOption.NOFOLLOW_LINKS)){
            if(Files.isSymbolicLink(backup)||!Files.isRegularFile(backup)||Files.size(backup)>128_000||!java.util.Arrays.equals(Files.readAllBytes(backup),legacyBytes))throw new IOException("已有 HUD 备份不匹配，原文件保留");
            return;
        }
        var tmp=Files.createTempFile(file.getParent(),"reality-hud-backup-",".tmp");
        try{Files.write(tmp,legacyBytes);Files.move(tmp,backup);}finally{Files.deleteIfExists(tmp);}
    }
    public synchronized boolean isBudgetPinned(String pin){return pinnedBudgets.contains(pin);}
    public synchronized boolean toggleBudgetPinned(String pin){
        com.reality.core.creator.trigger.CanvasBudgetDisplay.Key.fromPin(pin);
        var next=new LinkedHashSet<>(pinnedBudgets);boolean add=!next.remove(pin);if(add)next.add(pin);
        replace(new LinkedHashSet<>(pinnedVariables),next);return add;
    }
    public synchronized List<String> getPinnedBudgets(){return List.copyOf(pinnedBudgets);}

    public static ClientHudConfig getInstance() {
        return INSTANCE;
    }

    public ClientHudConfig() {
        resetToDefaults();
    }

    public synchronized void resetToDefaults() {
        replace(new LinkedHashSet<>(),Set.of());
    }

    public boolean isPinned(VariableId variableId) {
        if (variableId == null) {
            return false;
        }
        return pinnedVariables.contains(variableId);
    }

    public synchronized void setPinned(VariableId variableId, boolean pinned) {
        Objects.requireNonNull(variableId, "variableId must not be null");
        var next=new LinkedHashSet<>(pinnedVariables);
        if (pinned) {
            next.add(variableId);
        } else {
            next.remove(variableId);
        }
        replace(next);
    }

    public synchronized boolean togglePinned(VariableId variableId) {
        Objects.requireNonNull(variableId, "variableId must not be null");
        boolean next=!pinnedVariables.contains(variableId);setPinned(variableId,next);return next;
    }

    public synchronized List<VariableId> getPinnedVariables() {
        return Collections.unmodifiableList(new ArrayList<>(pinnedVariables));
    }
}

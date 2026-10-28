package com.reality.neoforge.compat.ysm;

import com.reality.core.creator.appearance.YsmSkin;
import net.neoforged.fml.ModList;
import java.util.*;

/** Creator-only, local-client query of the official loaded registry. Never reads model bytes. */
public final class YsmModelCatalog {
    public record Catalog(boolean supported,String version,List<String> models,String message) {}
    public static String json() {
        var container=ModList.get().getModContainerById("yes_steve_model");
        if(container.isEmpty())return com.reality.common.creator.schema.CreatorJson.JSON.toJson(new Catalog(false,"",List.of(),"当前客户端没有安装 YSM；可先填写模型 ID 保存草稿"));
        String version=container.get().getModInfo().getVersion().toString();
        try {
            String[] signature=signature(version);
            var registry=Class.forName("com.elfmcys.yesstevemodel."+signature[0]);
            var models=(Map<?,?>)registry.getMethod(signature[1]).invoke(null);
            var ids=ids(models);
            return com.reality.common.creator.schema.CreatorJson.JSON.toJson(new Catalog(true,version,ids,ids.isEmpty()?"YSM 尚未加载模型；等待模型同步或在 YSM 重新加载后刷新":"已读取当前客户端加载的模型 ID；其他观看者也需要相应模型"));
        }catch(ReflectiveOperationException|LinkageError|RuntimeException error) {
            return com.reality.common.creator.schema.CreatorJson.JSON.toJson(new Catalog(false,version,List.of(),"当前 YSM 模型目录不可读取；保留已填写的 ID，不修改 YSM 选择"));
        }
    }
    static String[] signature(String version) {
        return switch(version) {
            case "2.4.1" -> new String[]{"OOoOO0OO00OO0oOOo0Oo0o0O","oOO0OOoOOOO0OoooOO0oO000"};
            case "2.6.5-neoforge+mc1.21.1" -> new String[]{"oo0o0Oooo0OOO00OOo0OO000","oOoo00O0o0oO0o0oO00OO0O0"};
            default -> throw new IllegalArgumentException("Unverified YSM version");
        };
    }
    static List<String> ids(Map<?,?> models) {
        if(models==null)return List.of();
        if(models.size()>4096)throw new IllegalArgumentException("YSM model catalog too large");
        var result=new TreeSet<String>();
        for(var id:models.keySet())if(id instanceof String name){new YsmSkin(name,"default");result.add(name);}
        return List.copyOf(result);
    }
    private YsmModelCatalog() {}
}

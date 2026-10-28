package com.reality.common.creator.editor;

import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.appearance.YsmSkin;
import java.util.Set;

/** Read-only local render request, never an authored or published appearance. */
public record EditorSkinPreviewRequest(String source, String player, String model, String texture,
                                       double yaw, double pitch, double zoom,boolean animated,String known) {
    public EditorSkinPreviewRequest(String source,String player,String model,String texture,double yaw,double pitch,double zoom){this(source,player,model,texture,yaw,pitch,zoom,false,"");}
    public EditorSkinPreviewRequest(String source,String player,String model,String texture,double yaw,double pitch,double zoom,boolean animated){this(source,player,model,texture,yaw,pitch,zoom,animated,"");}
    public EditorSkinPreviewRequest {
        known=known==null?"":known;if(!known.isEmpty()&&!known.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("预览版本无效");
        if(source==null||!Set.of("original","fixed_player","online_random","ysm").contains(source))
            throw new IllegalArgumentException("未知皮肤预览来源");
        player=PlayerIdentity.normalize(player);
        model=model==null?"":model;texture=texture==null?"default":texture;
        if(source.equals("ysm"))new YsmSkin(model,texture);
        if(source.equals("fixed_player")&&player.isBlank())throw new IllegalArgumentException("请先填写皮肤来源玩家");
        if(!Double.isFinite(yaw)||Math.abs(yaw)>360||!Double.isFinite(pitch)||Math.abs(pitch)>80
                ||!Double.isFinite(zoom)||zoom<.2||zoom>3)throw new IllegalArgumentException("皮肤预览角度或缩放超出范围");
    }
}

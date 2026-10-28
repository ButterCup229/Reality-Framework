package com.reality.core.creator.effect;

/** Opt-in presentation only. Never influences the underlying effect or permission. */
public record CanvasStatusPresentation(boolean visible,String name,String description,String icon) {
    public CanvasStatusPresentation {
        name=name==null?"":name.strip();description=description==null?"":description.strip();icon=icon==null?"":icon.strip();
        if(name.length()>128||description.length()>1024||icon.length()>256||name.indexOf('\u0000')>=0||description.indexOf('\u0000')>=0)
            throw new IllegalArgumentException("状态名称最多128字，描述最多1024字");
        if(!icon.isEmpty()&&!icon.matches("(?:item|texture):[a-z0-9_.-]+:[a-z0-9_./-]+"))
            throw new IllegalArgumentException("状态图标使用 item:模组:物品ID 或 texture:模组:textures/路径.png，不接受网址或本地路径");
        if(icon.contains("..")||icon.startsWith("texture:")&&(!icon.substring(icon.indexOf(':',8)+1).startsWith("textures/")||!icon.endsWith(".png")))
            throw new IllegalArgumentException("状态纹理必须是资源包 textures/ 下的 PNG");
    }
    public String displayName(String fallback){return name.isBlank()?fallback:name;}
    public static boolean shown(CanvasStatusPresentation presentation){return presentation!=null&&presentation.visible();}
}

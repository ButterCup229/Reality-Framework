package com.reality.core.creator.media;

/** Per-recipient game-engine bus overlay, independent of the optional voice mod. */
public record CanvasGameSoundEffect(boolean sustained, int priority, AudioEffectSettings settings, java.util.List<String> categories, String voiceDirection) {
    public static final java.util.List<String> DEFAULT_CATEGORIES=java.util.List.of("master","music","record","weather","block","hostile","neutral","player","ambient","voice","media");
    public static final java.util.Set<String> CATEGORIES=java.util.Set.of("master","music","record","weather","block","hostile","neutral","player","ambient","voice","media","voice_chat");
    public CanvasGameSoundEffect(boolean sustained,int priority,AudioEffectSettings settings){this(sustained,priority,settings,DEFAULT_CATEGORIES);}
    public CanvasGameSoundEffect(boolean sustained,int priority,AudioEffectSettings settings,java.util.List<String> categories){this(sustained,priority,settings,categories,"both");}
    public CanvasGameSoundEffect {
        java.util.Objects.requireNonNull(settings).validateGameBus();
        voiceDirection=voiceDirection==null?"both":voiceDirection;
        if(!java.util.Set.of("send","receive","both").contains(voiceDirection))throw new IllegalArgumentException("语音覆盖方向无效");
        if(categories==null||categories.isEmpty()||categories.size()>CATEGORIES.size()||!CATEGORIES.containsAll(categories)||new java.util.HashSet<>(categories).size()!=categories.size())
            throw new IllegalArgumentException("请选择有效且不重复的声音覆盖类别");
        categories=categories.stream().sorted().toList();
    }
}

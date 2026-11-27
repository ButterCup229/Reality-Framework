package com.reality.core.creator.media;

import com.reality.core.creator.player.PlayerIdentity;

import java.util.Set;

/** Temporary rule overlay; never changes Voice Chat's personal configuration or microphone state. */
public record CanvasVoiceAction(boolean sustained, String send, String receive,
                                Double distance, Double whisperDistance, Double inputGain, Double outputGain,
                                String groupMode, String groupName, String groupType, boolean lockGroup,
                                java.util.List<String> sendTo, java.util.List<String> receiveFrom,
                                Double inputPitch, Double outputPitch, AudioEffectChain inputEffects, AudioEffectChain outputEffects) {
    public CanvasVoiceAction(boolean sustained,String send,String receive,Double distance,Double whisperDistance,Double inputGain,Double outputGain,String groupMode,String groupName,String groupType,boolean lockGroup,java.util.List<String> sendTo,java.util.List<String> receiveFrom,Double inputPitch,Double outputPitch){this(sustained,send,receive,distance,whisperDistance,inputGain,outputGain,groupMode,groupName,groupType,lockGroup,sendTo,receiveFrom,inputPitch,outputPitch,null,null);}
    public CanvasVoiceAction(boolean sustained,String send,String receive,Double distance,Double whisperDistance,Double inputGain,Double outputGain,String groupMode,String groupName,String groupType,boolean lockGroup){this(sustained,send,receive,distance,whisperDistance,inputGain,outputGain,groupMode,groupName,groupType,lockGroup,java.util.List.of(),java.util.List.of());}
    public CanvasVoiceAction(boolean sustained,String send,String receive,Double distance,Double whisperDistance,Double inputGain,Double outputGain,String groupMode,String groupName,String groupType,boolean lockGroup,java.util.List<String> sendTo,java.util.List<String> receiveFrom){this(sustained,send,receive,distance,whisperDistance,inputGain,outputGain,groupMode,groupName,groupType,lockGroup,sendTo,receiveFrom,null,null);}
    public CanvasVoiceAction {
        sendTo=identities(sendTo);receiveFrom=identities(receiveFrom);
        if (!Set.of("keep", "allow", "deny").contains(send) || !Set.of("keep", "allow", "deny").contains(receive)
                || !Set.of("keep", "join", "leave").contains(groupMode)
                || !Set.of("NORMAL", "OPEN", "ISOLATED").contains(groupType))
            throw new IllegalArgumentException("语音控制选项无效");
        for (Double value : new Double[]{distance, whisperDistance})
            if (value != null && (!Double.isFinite(value) || value < 0 || value > Float.MAX_VALUE))
                throw new IllegalArgumentException("语音距离必须是非负、可表示的有限数值");
        for (Double value : new Double[]{inputGain, outputGain})
            if (value != null && (!Double.isFinite(value) || value < 0 || value > 4))
                throw new IllegalArgumentException("语音临时增益为 0–4；不会开启个人已静音的麦克风");
        // Semitones: null leaves the lower-priority value in place; zero explicitly restores original pitch.
        for (Double value : new Double[]{inputPitch, outputPitch})
            if (value != null && (!Double.isFinite(value) || value < -12 || value > 12))
                throw new IllegalArgumentException("语音变调必须为 -12 到 12 半音的有限数值");
        if (groupName == null || groupName.length() > 64 || groupName.chars().anyMatch(Character::isISOControl)
                || groupMode.equals("join") && groupName.isBlank())
            throw new IllegalArgumentException("加入规则语音组需要名称（最多 64 字）");
        if (lockGroup && groupMode.equals("keep")) throw new IllegalArgumentException("锁定群组需要选择加入或离开群组");
    }
    private static java.util.List<String> identities(java.util.List<String> values){
        if(values==null)return java.util.List.of();if(values.size()>32)throw new IllegalArgumentException("语音名单最多 32 名玩家");
        var result=new java.util.LinkedHashSet<String>();for(String value:values){String id=PlayerIdentity.normalize(value==null?null:value.trim());if(id.isBlank())throw new IllegalArgumentException("语音名单不能包含空玩家");result.add(id.toLowerCase(java.util.Locale.ROOT));}return java.util.List.copyOf(result);
    }
}

package com.reality.core.creator.media;

import java.util.*;

/** Versioned, bounded sample-clock parameter curves. No scripts, wall clock or world state. */
public final class AudioAutomation {
    public record Point(double seconds,double value) {
        public Point { if(!Double.isFinite(seconds)||seconds<0||seconds>1800||!Double.isFinite(value))throw new IllegalArgumentException("音效关键帧无效"); }
    }
    public static final Map<String,Set<String>> PARAMETERS=Map.of(
        "gain_db",Set.of("gainDb"),
        "lowpass2",Set.of("frequencyHz","q"),"highpass2",Set.of("frequencyHz","q"),
        "peaking_eq",Set.of("frequencyHz","q","gainDb"),
        "spectral_voice",Set.of("pitchSemitones","formantSemitones"),
        "sidechain_compressor",Set.of("thresholdDb","ratio","makeupDb"),
        "deesser",Set.of("thresholdDb","maxReductionDb"));
    public static Map<String,List<Point>> validate(String type,Map<String,List<Point>> curves) {
        if(curves==null||curves.isEmpty())return Map.of();
        if(curves.size()>4||!PARAMETERS.getOrDefault(type,Set.of()).containsAll(curves.keySet()))throw new IllegalArgumentException("该参数不支持自动化");
        var result=new TreeMap<String,List<Point>>();
        curves.forEach((key,points)->{
            if(points==null||points.isEmpty()||points.size()>16)throw new IllegalArgumentException("每条曲线需要 1–16 个关键帧");
            double previous=-1;var spec=AudioEffectTypes.specs().get(type).parameters().get(key);
            for(var point:points){if(point==null||point.seconds()<=previous||point.value()<spec.min()||point.value()>spec.max())throw new IllegalArgumentException("关键帧须按时间严格递增，且数值有效");previous=point.seconds();}
            result.put(key,List.copyOf(points));
        });
        return Collections.unmodifiableMap(result);
    }
    public static double value(List<Point> points,double seconds) {
        if(seconds<=points.getFirst().seconds())return points.getFirst().value();
        for(int i=1;i<points.size();i++){var next=points.get(i);if(seconds<=next.seconds()){var prev=points.get(i-1);double f=(seconds-prev.seconds())/(next.seconds()-prev.seconds());return prev.value()+(next.value()-prev.value())*f;}}
        return points.getLast().value();
    }
    private AudioAutomation(){}
}

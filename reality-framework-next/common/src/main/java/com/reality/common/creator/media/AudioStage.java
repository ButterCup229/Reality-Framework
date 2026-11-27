package com.reality.common.creator.media;

/** One mono sample clock, owned exclusively by its stream's audio/decoder thread. */
interface AudioStage { double apply(double input); default int latencyFrames(){return 0;} }

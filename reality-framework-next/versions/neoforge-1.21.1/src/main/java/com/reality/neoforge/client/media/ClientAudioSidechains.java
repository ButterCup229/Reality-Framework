package com.reality.neoforge.client.media;

import com.reality.common.creator.media.AudioSidechainBus;

/** One local audio session; only levels from already permitted playback/capture are published. */
public final class ClientAudioSidechains {
    public static final AudioSidechainBus BUS=new AudioSidechainBus();
    private ClientAudioSidechains(){}
}

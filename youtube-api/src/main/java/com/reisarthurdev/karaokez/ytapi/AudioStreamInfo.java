package com.reisarthurdev.karaokez.ytapi;

public final class AudioStreamInfo {
    public final String url;
    /** "m4a", "webm", ... */
    public final String format;
    public final int averageBitrate;
    /** Faixa original (não dublada). */
    public final boolean original;

    public AudioStreamInfo(String url, String format, int averageBitrate, boolean original) {
        this.url = url;
        this.format = format;
        this.averageBitrate = averageBitrate;
        this.original = original;
    }
}

package com.reisarthurdev.karaokez.ytapi;

public final class SongItem {
    public final String videoId;
    public final String title;
    public final String artist;
    public final long durationSec;
    public final String thumbnailUrl;

    public SongItem(String videoId, String title, String artist, long durationSec, String thumbnailUrl) {
        this.videoId = videoId;
        this.title = title;
        this.artist = artist;
        this.durationSec = durationSec;
        this.thumbnailUrl = thumbnailUrl;
    }
}

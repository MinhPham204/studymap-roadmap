package com.techmap.learning.exception;

import java.util.List;

public class VideoGateException extends AppException {
    public record MissingVideo(String resourceId, String title, long maxWatchedMillis, long durationMillis) { }

    private final List<MissingVideo> missingVideos;

    public VideoGateException(List<MissingVideo> missingVideos) {
        super(ErrorCode.VIDEO_GATE_NOT_MET);
        this.missingVideos = List.copyOf(missingVideos);
    }

    public List<MissingVideo> getMissingVideos() { return missingVideos; }
}

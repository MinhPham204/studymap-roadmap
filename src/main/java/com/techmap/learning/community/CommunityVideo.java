package com.techmap.learning.community;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Field;

/** The single clip of a post. Values come from storage (never from the client) when the clip is attached. */
@Getter
@Setter
public class CommunityVideo {
    @Field("file_id")
    private String fileId;
    @Field("content_type")
    private String contentType;
    @Field("size")
    private long size;
    @Field("duration_millis")
    private long durationMillis;

    public static CommunityVideo of(String fileId, String contentType, long size, long durationMillis) {
        var video = new CommunityVideo();
        video.fileId = fileId; video.contentType = contentType; video.size = size; video.durationMillis = durationMillis;
        return video;
    }
}

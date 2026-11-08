package com.techmap.learning.mylearning;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class MyLearningItemId {
    private MyLearningItemId() {}
    public static String of(String userId, String roadmapId, String nodeId, MyLearningTargetType type,
                            String resourceUrl, String allocationId) {
        String key=String.join("|",userId,roadmapId,nodeId,type.name(),resourceUrl==null?"":resourceUrl.trim(),allocationId==null?"":allocationId);
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}

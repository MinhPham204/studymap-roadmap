package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

final class ClassMutationIdentity {
    private ClassMutationIdentity() {}
    static String requestId(String value) {
        if (value == null || !value.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        return value.toLowerCase(Locale.ROOT);
    }
    static String fingerprint(Object... fields) {
        StringBuilder text = new StringBuilder();
        for (Object field : fields) {
            String value = field == null ? null : field.toString();
            text.append(value == null ? -1 : value.length()).append(':');
            if (value != null) text.append(value);
        }
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}

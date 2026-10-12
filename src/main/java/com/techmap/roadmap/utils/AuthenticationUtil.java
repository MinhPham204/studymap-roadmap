package com.techmap.roadmap.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

@Slf4j
public class AuthenticationUtil {
    public static String getUserIdFromToken() {
        String userId = SecurityContextHolder.getContext().getAuthentication().getName();
        log.info("userId from authentication util:" + userId);
        return userId;
    }

    public static String getUserNameFromToken() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            String name = jwt.getClaimAsString("name");
            if (name != null && !name.isBlank())
                return name;
            name = jwt.getClaimAsString("preferred_username");
            if (name != null && !name.isBlank())
                return name;
        }
        return getUserIdFromToken();
    }

    public static boolean hasRole(String role) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null)
            return false;
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equals(role));
    }

    public static String extractTokenFromCookie(String cookieHeader) {
        // Ví dụ cookieHeader: "token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...; Path=/"
        for (String pair : cookieHeader.split(";")) {
            String trimmed = pair.trim();
            if (trimmed.startsWith("access_token=")) {
                return trimmed.substring("access_token=".length());
            }
        }
        return null;
    }
}

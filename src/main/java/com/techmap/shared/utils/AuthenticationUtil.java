package com.techmap.shared.utils;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

@Slf4j
public class AuthenticationUtil {
  public static String getRawTokenString() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
      return "Bearer " + jwt.getTokenValue();
    }
    throw new AppException(ErrorCode.UNAUTHENTICATED);
  }

  public static String getUserIdFromToken() {
    String userId = SecurityContextHolder.getContext().getAuthentication().getName();
    log.info("userId from authentication util:" + userId);
    return userId;
  }

  /** Caller id, or null when the caller is anonymous or not authenticated (public endpoints). */
  public static String getUserIdOrNull() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
      return null;
    }
    return authentication.getName();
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
    if (authentication == null || role == null || role.isBlank()) {
      return false;
    }

    String normalizedRole = role.startsWith("ROLE_") ? role.substring(5) : role;
    String prefixedRole = "ROLE_" + normalizedRole;

    return authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .anyMatch(authority -> prefixedRole.equals(authority) || normalizedRole.equals(authority));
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

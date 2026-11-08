package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ClassRoadmapAllocationControllerTest {
    @Test
    void invalidAllocationReturnsForbiddenWithTheExistingApiErrorContract() throws Exception {
        var service = mock(ClassRoadmapAllocationService.class);
        when(service.getPublished("class", "invalid", "student"))
                .thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        var mvc = MockMvcBuilders.standaloneSetup(new ClassRoadmapAllocationController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var jwt = Jwt.withTokenValue("unit-test").header("alg", "none").subject("student").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        try {
            mvc.perform(get("/api/classes/class/allocations/invalid/published"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1004));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}

package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ClassRoadmapAllocationControllerTest {
    private final ClassRoadmapAllocationService service = mock(ClassRoadmapAllocationService.class);
    private MockMvc mvc;

    @BeforeEach void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("teacher", "unused"));
        mvc = MockMvcBuilders.standaloneSetup(new ClassRoadmapAllocationController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test void missingPublishedReturnsStructuredNotFoundInsteadOfUnhandledException() throws Exception {
        when(service.getPublished("class", "allocation", "teacher"))
                .thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        mvc.perform(get("/api/classes/class/allocations/allocation/published"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ErrorCode.ROADMAP_VERSION_NOT_FOUND.getCode()))
                .andExpect(jsonPath("$.message").value(ErrorCode.ROADMAP_VERSION_NOT_FOUND.getMessage()));
    }

    @Test void learningItemsAlsoReportsMissingPublishedAsNotFound() throws Exception {
        when(service.learningItems("class", "allocation", "teacher"))
                .thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        mvc.perform(get("/api/classes/class/allocations/allocation/learning-items"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ErrorCode.ROADMAP_VERSION_NOT_FOUND.getCode()));
    }

    @Test void accessDenialKeepsItsOwnStatusAndCode() throws Exception {
        when(service.getPublished("class", "allocation", "teacher"))
                .thenThrow(new AppException(ErrorCode.FORBIDDEN));
        mvc.perform(get("/api/classes/class/allocations/allocation/published"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.FORBIDDEN.getCode()));
    }

    @Test void invalidAllocationKeepsExistingAccessErrorContract() throws Exception {
        when(service.getPublished("class", "invalid", "teacher"))
                .thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        mvc.perform(get("/api/classes/class/allocations/invalid/published"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.CANNOT_ACCESS_RESOURCE.getCode()));
    }
}

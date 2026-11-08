package com.techmap.learning.mylearning;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.techmap.learning.mylearning.MyLearningDtos.*;
import com.techmap.shared.exception.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class MyLearningControllerTest {
    MyLearningService service=mock(MyLearningService.class);
    MockMvc mvc=MockMvcBuilders.standaloneSetup(new MyLearningController(service)).build();
    @BeforeEach void setup(){var jwt=Jwt.withTokenValue("test").header("alg","none").claim("sub","student").build();SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void jwtUserWinsOverBodySpoof()throws Exception{
        mvc.perform(put("/learning/api/v1/my-learning/items").contentType("application/json").content("{\"roadmapId\":\"r\",\"nodeId\":\"n\",\"userId\":\"victim\",\"bookmarked\":true}" )).andExpect(status().isOk());
        verify(service).saveState(eq("student"),argThat(r->r.roadmapId().equals("r")&&Boolean.TRUE.equals(r.bookmarked())));
    }
    @Test void parametersPassedAndNodeContext()throws Exception{
        mvc.perform(get("/api/v1/my-learning/items?filter=NOTES&q=hello&page=2&size=30")).andExpect(status().isOk());verify(service).list("student",Filter.NOTES,"hello",2,30);
        mvc.perform(get("/api/v1/my-learning/node-state?roadmapId=r&nodeId=n&allocationId=a")).andExpect(status().isOk());verify(service).nodeState("student","r","n","a");
    }
    @Test void validationAndMalformedBodiesAre400()throws Exception{
        mvc.perform(put("/api/v1/my-learning/items").contentType("application/json").content("{\"roadmapId\":\"\",\"nodeId\":\"n\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(1002));
        mvc.perform(put("/api/v1/my-learning/items").contentType("application/json").content("{")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/my-learning/items").contentType("application/json").content("{\"roadmapId\":\"r\",\"nodeId\":\"n\",\"note\":\""+"x".repeat(50001)+"\"}")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void sharedExceptionsHaveCorrectStatusAndCode()throws Exception{
        when(service.nodeState("student","r","n",null)).thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        mvc.perform(get("/api/v1/my-learning/node-state?roadmapId=r&nodeId=n")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1004));
        doThrow(new AppException(ErrorCode.RESOURCE_NOT_FOUND)).when(service).deleteItem("student","other");
        mvc.perform(delete("/api/v1/my-learning/items/other")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(1016));
    }
    @Test void badFilterIs400()throws Exception{mvc.perform(get("/api/v1/my-learning/items?filter=UNKNOWN")).andExpect(status().isBadRequest());}
    @Test void noPrivateIdentityOrLessonInDto(){assertTrue(java.util.Arrays.stream(ItemView.class.getRecordComponents()).noneMatch(c->List.of("userId","content","nodes").contains(c.getName())));}
}

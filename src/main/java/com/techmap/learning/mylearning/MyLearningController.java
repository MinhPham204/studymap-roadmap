package com.techmap.learning.mylearning;

import static com.techmap.learning.mylearning.MyLearningDtos.*;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping({"/api/v1/my-learning","/learning/api/v1/my-learning"})
@PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
public class MyLearningController {
    private final MyLearningService service;
    private String user() {
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof Jwt))throw new AppException(ErrorCode.UNAUTHENTICATED);
        return AuthenticationUtil.getUserIdFromToken();
    }
    private <T> ApiResponse<T> ok(T result){return ApiResponse.<T>builder().result(result).build();}
    @GetMapping("/roadmaps/{roadmapId}/started")
    public ApiResponse<Boolean> started(@PathVariable String roadmapId) { return ok(service.hasStartedRoadmap(user(), roadmapId)); }
    @PostMapping("/roadmaps/{roadmapId}/start")
    public ApiResponse<Boolean> start(@PathVariable String roadmapId, @RequestParam(required=false) String allocationId) { service.startRoadmap(user(), roadmapId, allocationId); return ok(true); }
    @GetMapping("/roadmaps")
    public ApiResponse<java.util.List<MyLearningService.LearningRoadmap>> roadmaps() { return ok(service.learningRoadmaps(user())); }
    @GetMapping("/class-roadmaps")
    public ApiResponse<java.util.List<MyLearningService.ClassLearningRoadmap>> classRoadmaps() { return ok(service.classLearningRoadmaps(user())); }
    @PutMapping("/items")
    public ApiResponse<?> save(@Valid @RequestBody SaveRequest request){return ok(service.saveState(user(),request));}
    @GetMapping("/items")
    public ApiResponse<?> list(@RequestParam(defaultValue="ALL") Filter filter,@RequestParam(required=false) String q,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ok(service.list(user(),filter,q,page,size));}
    @GetMapping("/node-state")
    public ApiResponse<?> node(@RequestParam String roadmapId,@RequestParam String nodeId,@RequestParam(required=false) String allocationId){return ok(service.nodeState(user(),roadmapId,nodeId,allocationId));}
    @DeleteMapping("/items/{id}")
    public ApiResponse<?> delete(@PathVariable String id){service.deleteItem(user(),id);return ok(null);}
    @GetMapping("/legacy-notes")
    public ApiResponse<?> legacy(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ok(service.legacyNotes(user(),page,size));}
    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Void>> failure(AppException failure){return error(failure.getErrorCode());}
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> forbidden(AccessDeniedException failure){return error(ErrorCode.FORBIDDEN);}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception failure){return error(ErrorCode.METHOD_ARGUMENT_NOT_VALID);}
    private ResponseEntity<ApiResponse<Void>> error(ErrorCode code){return ResponseEntity.status(code.getStatusCode()).body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());}
}

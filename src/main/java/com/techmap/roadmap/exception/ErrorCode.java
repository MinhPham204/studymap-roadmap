package com.techmap.roadmap.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/*
 * Error start with 1 is error for all roadmap services.
 * */
@Getter
public enum ErrorCode {
    UNCATEGORIZED_EXCEPTION(9999, "Uncategorized error", HttpStatus.INTERNAL_SERVER_ERROR),
    ROADMAP_NOT_EXISTED(1001, "Roadmap doesn't existed", HttpStatus.BAD_REQUEST),
    METHOD_ARGUMENT_NOT_VALID(1002, "Argument not valid", HttpStatus.BAD_REQUEST),
    UNAUTHENTICATED(1003, "Unauthenticated", HttpStatus.UNAUTHORIZED),
    CANNOT_ACCESS_RESOURCE(1004, "You cannot access this roadmap", HttpStatus.FORBIDDEN),
    CANNOT_SET_OWNER_ID_FOR_PERMISSION(1005, "You cannot set owner id for roadmap permission", HttpStatus.BAD_REQUEST),
    USER_NOT_EXIST_WHEN_UPDATE_PERMISSION(1006, "Userid not exist when update permission", HttpStatus.BAD_REQUEST),
    USER_ALREADY_EXIST_IN_ROADMAP_PERMISSION(1007, "This user already exist in roadmap permission",
            HttpStatus.BAD_REQUEST),
    NODE_NOT_EXISTED(1008, "Node not exist", HttpStatus.BAD_REQUEST),
    FORBIDDEN(1009, "You can not do this action", HttpStatus.FORBIDDEN),
    ROADMAP_CATEGORY_NOT_EXIST(1010, "Roadmap category not exist", HttpStatus.BAD_REQUEST),
    FILE_NOT_FOUND(1011, "File not found", HttpStatus.BAD_REQUEST),
    USER_NOT_FOUND(1012, "User not found in roadmap permissions", HttpStatus.NOT_FOUND),
    USER_NOT_TEACHER(1013, "User is not a teacher in this roadmap", HttpStatus.BAD_REQUEST),
    USER_NOT_STUDENT(1014, "User is not a student in this roadmap", HttpStatus.BAD_REQUEST),
    INVALID_AI_ROADMAP_PAYLOAD(1015, "Invalid AI-generated roadmap payload", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND(1016, "Resource not found in roadmap", HttpStatus.NOT_FOUND),
    INVALID_RESOURCE_URL(1017, "Invalid resource URL", HttpStatus.BAD_REQUEST),
    TEACHER_ROLE_REQUIRED(1018, "Only teachers can create roadmaps", HttpStatus.FORBIDDEN),
    COMMENT_NOT_FOUND(1019, "Comment not found", HttpStatus.NOT_FOUND),
    INVALID_COMMENT_REPLY_TARGET(1020, "Reply target is invalid", HttpStatus.BAD_REQUEST);

    ErrorCode(int code, String message, HttpStatusCode statusCode) {
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }

    private final int code;
    private final String message;
    private final HttpStatusCode statusCode;
}

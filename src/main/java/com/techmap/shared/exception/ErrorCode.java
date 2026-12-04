package com.techmap.shared.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/*
 * Error start with 1 is error for all roadmap services.
 * */
@Getter
public enum ErrorCode {
    ROADMAP_WRITE_CONFLICT(1032, "Roadmap changed; reload before saving", HttpStatus.CONFLICT),
    PAYMENT_PLAN_LIMITS_UNAVAILABLE(1033, "Cannot verify plan limits right now. Please try again later.", HttpStatus.SERVICE_UNAVAILABLE),
    CHAT_SOURCE_NOT_FOUND(1034, "Node source not found", HttpStatus.NOT_FOUND),
    STORAGE_SERVICE_UNAVAILABLE(1035, "Storage service is temporarily unavailable", HttpStatus.SERVICE_UNAVAILABLE),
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
    INVALID_COMMENT_REPLY_TARGET(1020, "Reply target is invalid", HttpStatus.BAD_REQUEST),
    ASSIGNMENT_NOT_FOUND(1021, "Assignment not found", HttpStatus.NOT_FOUND),
    ASSIGNMENT_SUBMISSION_DUPLICATE(1022, "You have already submitted this assignment", HttpStatus.CONFLICT),
    ASSIGNMENT_SUBMISSION_NOT_FOUND(1023, "Assignment submission not found", HttpStatus.NOT_FOUND),
    ASSIGNMENT_TYPE_MISMATCH(1024, "File URL update is only allowed for FILE_UPLOAD assignments",
            HttpStatus.BAD_REQUEST),
    ROADMAP_LIMIT_EXCEEDED(1025, "You have reached the maximum number of roadmaps for your plan. Please upgrade to create more.",
            HttpStatus.PAYMENT_REQUIRED),
    ASSIGNMENT_NOT_OPEN(1026, "Assignment submission has not started yet.", HttpStatus.BAD_REQUEST),
    ASSIGNMENT_SUBMISSION_CLOSED(1027, "Assignment submission window has closed.", HttpStatus.BAD_REQUEST),
    ASSIGNMENT_GRADING_NOT_OPEN(1028, "Assignments can only be graded after the deadline.", HttpStatus.BAD_REQUEST),
    GLOSSARY_ENTRY_NOT_FOUND(1029, "Glossary entry not found", HttpStatus.NOT_FOUND),
    GLOSSARY_ENTRY_ALREADY_EXISTS(1030, "Glossary entry already exists on this roadmap", HttpStatus.CONFLICT),
    KNOWLEDGE_CHECK_FAILED(1031, "Knowledge check operation failed", HttpStatus.BAD_REQUEST),
    CLASS_NOT_FOUND(1042, "Class not found", HttpStatus.NOT_FOUND),
    CLASS_INVITATION_NOT_FOUND(1043, "Class invitation not found", HttpStatus.NOT_FOUND),
    CLASS_GROUP_NOT_FOUND(1044, "Class group not found", HttpStatus.NOT_FOUND),
    CLASS_GROUP_INVALID_MEMBER(1045, "Group members must be current students of this class", HttpStatus.BAD_REQUEST),
    CLASS_ALLOCATION_CONFLICT(1060, "The allocation changed. Reload before saving again.", HttpStatus.CONFLICT),
    CLASS_ANNOUNCEMENT_NOT_FOUND(1046, "Class announcement not found", HttpStatus.NOT_FOUND),
    CLASS_ANNOUNCEMENT_CONFLICT(1061, "The announcement changed. Reload before saving again.", HttpStatus.CONFLICT),
    CLASS_SETTINGS_CONFLICT(1062, "The class settings changed. Reload before saving again.", HttpStatus.CONFLICT),
    CLASS_ENROLLMENT_CLOSED(1063, "This class is not accepting new students.", HttpStatus.CONFLICT),
    CLASS_ASSIGNMENT_NOT_PUBLISHED(1064, "Publish this assignment before assigning it to a class.", HttpStatus.CONFLICT),
    BULK_COMPLETION_RETIRED(1047, "Bulk completion is no longer supported. Completion requires learning evidence.", HttpStatus.GONE),
    COMPLETION_EVIDENCE_REQUIRED(1048, "Completion is calculated from learning requirements and cannot be set manually.", HttpStatus.FORBIDDEN),
    DRAFT_CHECKPOINT_NOT_CONFIRMED(1038, "Draft checkpoint was not confirmed as persisted. Publish was not created.", HttpStatus.CONFLICT),
    ROADMAP_VERSION_NOT_FOUND(1039, "Published roadmap version was not found.", HttpStatus.NOT_FOUND),
    DRAFT_PUBLISHED_CONFLICT(1040, "The current Published roadmap changed after this Draft was based on it. Review the changes before publishing.", HttpStatus.CONFLICT),
    PLACEMENT_RECONCILIATION_REQUIRED(1041, "Resolve class-only activities on nodes removed from this Draft before publishing.", HttpStatus.CONFLICT),
    LEARNING_ASSET_IMMUTABLE(1049, "This learning asset is attached to Published content or a class allocation. Duplicate it to make changes.", HttpStatus.CONFLICT),
    RESOURCE_STUDY_SESSION_INVALID(1050, "Study session is missing, expired or does not match this resource.", HttpStatus.CONFLICT),
    RESOURCE_READER_END_REQUIRED(1051, "Reach the end in the reader before confirming completion.", HttpStatus.CONFLICT),
    RESOURCE_STUDY_REVISION_CHANGED(1052, "Published resource changed. Reopen the current content.", HttpStatus.CONFLICT),
    RESOURCE_STUDY_KIND_INVALID(1053, "This resource does not support the requested study action.", HttpStatus.BAD_REQUEST),
    COMMUNITY_REPORT_DUPLICATE(1054, "You already reported this content", HttpStatus.CONFLICT),
    TOO_MANY_REQUESTS(1055, "Too many requests. Please try again later.", HttpStatus.TOO_MANY_REQUESTS),
    COMMUNITY_SUBMISSION_STALE(1056, "The author changed this submission. Reload and review it again.", HttpStatus.CONFLICT),
    COMMUNITY_VIDEO_INVALID(1057, "The video clip is not valid", HttpStatus.BAD_REQUEST);

    ErrorCode(int code, String message, HttpStatusCode statusCode) {
        this.code = code;
        this.message = message;
        this.statusCode = statusCode;
    }

    private final int code;
    private final String message;
    private final HttpStatusCode statusCode;
}

# Data Models Reference

This document describes the data models and DTOs used in the Roadmap Service.

> For the authoritative MongoDB collection layout, see [`DATABASE_SCHEMA.md`](./DATABASE_SCHEMA.md).

## Request DTOs

### Roadmap Management

#### CreateRoadMapRequest

```json
{
  "name": "string (3-100 chars, required)",
  "description": "string (3-100 chars, required)",
  "roadmapCategoryId": "string (optional)",
  "teacherIds": "string[] (optional)",
  "studentIds": "string[] (optional)"
}
```

#### AIGeneratedRoadmapImportRequest

```json
{
  "name": "string (3-100 chars, required)",
  "description": "string (3-100 chars, required)",
  "roadmapCategoryId": "string (required)",
  "teacherIds": "string[] (optional)",
  "studentIds": "string[] (optional)",
  "nodes": [
    {
      "nodeId": "string (required)",
      "label": "string (required)",
      "content": "string (optional)",
      "trackingStatus": "PENDING | IN_PROGRESS | DONE | SKIP (optional)",
      "nodeType": "TOPIC_NODE | NO_TOPIC_NODE (optional)",
      "style": {
        "position": { "x": 100, "y": 200 },
        "measured": { "width": 220, "height": 72 },
        "type": "string",
        "decoration": {}
      }
    }
  ],
  "edges": [
    {
      "edgeId": "string (required)",
      "source": "string (required, must match nodeId)",
      "target": "string (required, must match nodeId)",
      "style": {
        "sourceHandle": "string|null",
        "targetHandle": "string|null",
        "type": "string",
        "animated": true,
        "markerStart": {},
        "markerEnd": {},
        "decoration": {}
      }
    }
  ]
}
```

#### NodeRequest

```json
{
  "nodeId": "string",
  "label": "string (required)",
  "content": "string (required)",
  "nodeType": "enum (TOPIC, etc.)",
  "resources": [
    {
      "resourceId": "string",
      "url": "string",
      "type": "string"
    }
  ],
  "style": {
    "backgroundColor": "#ffffff",
    "width": 200,
    "height": 100
  },
  "status": "PENDING | IN_PROGRESS | DONE | SKIP"
}
```

#### NodeStatusRequest

```json
{
  "nodeId": "string",
  "status": "PENDING | IN_PROGRESS | DONE | SKIP"
}
```

#### EdgeRequest

```json
{
  "edgeId": "string",
  "source": "string (required, max 100 chars)",
  "target": "string (required, max 100 chars)",
  "style": {
    "stroke": "#000000",
    "strokeWidth": 2
  }
}
```

#### RoadmapInfoRequest

```json
{
  "name": "string",
  "description": "string",
  "roadmapCategoryId": "string"
}
```

---

### Permission Management

#### UpdateStatusRoadmapRequest

```json
{
  "scope": "PRIVATE | PUBLIC | GROUP"
}
```

#### UpdateRoadmapPermissionRequest

```json
{
  "userId": "UUID (required, format: xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx)",
  "permission": "VIEW | EDIT"
}
```

#### RemoveRoadmapPermissionRequest

```json
{
  "userId": "UUID (required)"
}
```

---

### Role-Based Permission

#### AddTeacherRequest

```json
{
  "userId": "UUID (required)",
  "permission": "VIEW | EDIT (default: VIEW)"
}
```

#### AddStudentRequest

```json
{
  "userId": "UUID (required)",
  "permission": "VIEW | EDIT (default: VIEW)"
}
```

#### UpdateUserRoleRequest

```json
{
  "role": "STUDENT | TEACHER (required)"
}
```

---

### Progress Tracking

#### NodeTrackingUpdateRequest

```json
{
  "nodeId": "string",
  "status": "PENDING | IN_PROGRESS | DONE | SKIP"
}
```

### Learning / Quiz Management

> Quiz API payloads are documented here in the API layer. The `difficulty` and `passingScore` fields are no longer part of the public quiz contract. Quiz scoring always uses a fixed 100-point total distributed evenly across all questions.

#### CreateQuizRequest

```json
{
  "title": "string (required, max 255 chars)",
  "description": "string (optional, max 2000 chars)",
  "roadmapId": "string (optional)",
  "visible": "boolean (default: false)",
  "startDate": "ISO datetime (optional)",
  "endDate": "ISO datetime (optional, must be after startDate)",
  "durationMinutes": "integer >= 1 (optional)",
  "maxAttempts": "integer >= 1 (optional)"
}
```

#### UpdateQuizRequest

```json
{
  "title": "string (optional, 1-255 chars)",
  "description": "string (optional, max 2000 chars)",
  "roadmapId": "string (optional)",
  "startDate": "ISO datetime (optional)",
  "endDate": "ISO datetime (optional, must be after startDate)",
  "durationMinutes": "integer >= 1 (optional)",
  "maxAttempts": "integer >= 1 (optional)"
}
```

---

## Response DTOs

### Standard API Response

```json
{
  "code": 200,
  "message": "string (optional)",
  "result": "T (generic type)"
}
```

### PageResponse<T>

```json
{
  "currentPage": 1,
  "pageSize": 10,
  "totalPage": 5,
  "totalElement": 50,
  "data": []
}
```

### RoadmapResponse

```json
{
  "id": "string",
  "name": "string",
  "description": "string",
  "image": "string (URL)",
  "nodes": [],
  "edges": [],
  "scope": "PRIVATE | PUBLIC | GROUP",
  "ownerId": "UUID",
  "createdAt": "ISO datetime",
  "updatedAt": "ISO datetime"
}
```

### RolePermissionResponse

```json
{
  "userId": "UUID",
  "permission": "VIEW | EDIT | OWNER",
  "role": "STUDENT | TEACHER"
}
```

### RemoveRoadmapPermissionResponse

```json
{
  "userId": "UUID",
  "removed": true
}
```

### FileResponse

```json
{
  "fileName": "string",
  "fileUrl": "string"
}
```

### SubmitAssignmentRequest

> For file submissions, upload to `storage-service` first and send the returned `fileId` values here.

```json
{
  "textContent": "Optional text answer",
  "fileIds": ["550e8400-e29b-41d4-a716-446655440000"]
}
```

### AssignmentSubmissionResponse

```json
{
  "id": "submission-id",
  "assignmentId": "assignment-id",
  "roadmapId": "roadmap-id",
  "studentId": "student-id",
  "studentName": "Student One",
  "studentProfile": {
    "userId": "student-id",
    "displayName": "Student One",
    "avatarUrl": "https://cdn.example.com/avatar.png"
  },
  "textContent": "Optional text answer",
  "files": [
    {
      "fileId": "550e8400-e29b-41d4-a716-446655440000",
      "name": "stored-report.pdf",
      "originalName": "report.pdf",
      "contentType": "application/pdf",
      "size": 2048,
      "downloadUrl": "http://localhost:8088/storage/file/550e8400-e29b-41d4-a716-446655440000/download",
      "createdAt": "2026-04-07T10:15:30"
    }
  ],
  "status": "PENDING",
  "grade": null,
  "feedback": null,
  "submittedAt": "2026-04-07T10:20:00Z"
}
```

### RoadmapTrackingProgressResponse

```json
{
  "roadmapId": "string",
  "userId": "UUID",
  "nodeStatuses": [
    {
      "nodeId": "string",
      "status": "PENDING | IN_PROGRESS | DONE | SKIP"
    }
  ],
  "progressPercentage": 45.5
}
```

### NodeTrackingResponse

```json
{
  "nodeId": "string",
  "status": "PENDING | IN_PROGRESS | DONE | SKIP"
}
```

### QuizDetailResponse

```json
{
  "id": "string",
  "title": "string",
  "description": "string",
  "teacherId": "UUID",
  "roadmapId": "string",
  "roadmapName": "string",
  "visible": false,
  "startDate": "ISO datetime",
  "endDate": "ISO datetime",
  "durationMinutes": 10,
  "maxAttempts": 3,
  "createdAt": "ISO datetime",
  "updatedAt": "ISO datetime",
  "questionCount": 5,
  "statusTakeQuiz": "AVAILABLE | IN_PROGRESS | COMPLETED"
}
```

### QuizAvailableResponse

```json
{
  "id": "string",
  "title": "string",
  "description": "string",
  "teacherId": "UUID",
  "roadmapId": "string",
  "roadmapName": "string",
  "visible": true,
  "startDate": "ISO datetime",
  "endDate": "ISO datetime",
  "questionCount": 5,
  "durationMinutes": 10,
  "maxAttempts": 3,
  "createdAt": "ISO datetime",
  "updatedAt": "ISO datetime"
}
```

---

## Entities

### RoadMapAccessPermission

```json
{
  "userId": "UUID",
  "permission": "VIEW | EDIT | OWNER",
  "role": "STUDENT | TEACHER (nullable)"
}
```

### Node

```json
{
  "nodeId": "string",
  "label": "string",
  "content": "string",
  "nodeType": "enum",
  "resources": [],
  "style": {},
  "status": "enum"
}
```

### Edge

```json
{
  "edgeId": "string",
  "source": "string",
  "target": "string",
  "style": {}
}
```

---

## Enums

### EAccessStatusRoadmap

| Value   | Code | Description                     |
| ------- | ---- | ------------------------------- |
| PRIVATE | 1    | Only owner can access           |
| PUBLIC  | 2    | Anyone can view                 |
| GROUP   | 3    | Only permitted users can access |
| ALL     | 4    | Filter: all scopes              |

### ERoadMapPermission

| Value | Description                    |
| ----- | ------------------------------ |
| VIEW  | Can view the roadmap           |
| EDIT  | Can edit the roadmap           |
| OWNER | Full ownership (auto-assigned) |

### ERole

| Value   | Description  |
| ------- | ------------ |
| STUDENT | Student role |
| TEACHER | Teacher role |

### ENodeStatus

| Value       | Description          |
| ----------- | -------------------- |
| PENDING     | Not started          |
| IN_PROGRESS | Currently working on |
| DONE        | Completed            |
| SKIP        | Skipped              |

### ENodeType

| Value    | Description     |
| -------- | --------------- |
| TOPIC    | Main topic node |
| SUBTOPIC | Subtopic node   |
| RESOURCE | Resource node   |

---

## Validation Rules

### UUID Format

All `userId` fields must follow UUID format:

```
^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$
```

Example: `72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7`

### Required Fields

- Fields marked as `required` will return validation errors if missing
- `@NotNull` - Field cannot be null
- `@NotBlank` - Field cannot be null or empty string
- `@Size(min, max)` - String length constraints

### Default Values

- `AddTeacherRequest.permission` defaults to `VIEW`
- `AddStudentRequest.permission` defaults to `VIEW`

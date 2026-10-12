# Roadmap Service API Documentation

## Overview

The Roadmap Service is a microservice that provides APIs for managing learning roadmaps. It allows users to create, update, delete roadmaps, manage permissions, track progress, handle role-based access control for teachers and students, and run a full learning module (quizzes and assignments).

## Related Docs

- [`DATABASE_SCHEMA.md`](./DATABASE_SCHEMA.md) — MongoDB collections, relationships, and indexes
- [`DATA_MODELS.md`](./DATA_MODELS.md) — request/response DTOs and payload shapes
- [`LEARNING_MODULE.md`](./LEARNING_MODULE.md) — Quiz, Question, Assignment, and Quiz Attempt APIs
- [`ARCHITECTURE.md`](./ARCHITECTURE.md) — Service architecture and module overview
- [`ROADMAP_CATEGORY_CONTROLLER_FRONTEND.md`](./ROADMAP_CATEGORY_CONTROLLER_FRONTEND.md) — Category API frontend guide

## Base URL

```
http://localhost:8083/road-map
```

**Production:** `https://api.memap.id.vn:8280/roadmap-service/road-map`

## Authentication

All endpoints require JWT authentication via OAuth2/Keycloak.

**Header:** `Authorization: Bearer <access_token>`

---

## Table of Contents

1. [Roadmap Management](#1-roadmap-management)
2. [Access Permission Management](#2-access-permission-management)
3. [Role-Based Permission CRUD](#3-role-based-permission-crud)
4. [Progress Tracking](#4-progress-tracking)
5. [Resource Management](#5-resource-management)
6. [Interactions — Comments & Reactions](#6-interactions--comments--reactions)
7. [Notes](#7-notes)
8. [Focus Tracking](#8-focus-tracking)

---

## 1. Roadmap Management

### 1.1 Create Roadmap

Create a new roadmap.

- **URL:** `POST /api/roadmap`
- **Role:** `TEACHER`
- **Auth:** Required

**Request Body:**

```json
{
  "name": "Java Backend Developer Roadmap",
  "description": "Complete path to become a Java backend developer",
  "roadmapCategoryId": "category-uuid-here",
  "teacherIds": ["teacher-uuid-1", "teacher-uuid-2"],
  "studentIds": ["student-uuid-1", "student-uuid-2"]
}
```

**Response:**

```json
{
  "code": 200,
  "message": null,
  "result": {
    "id": "roadmap-id-uuid",
    "name": "Java Backend Developer Roadmap",
    "description": "Complete path to become a Java backend developer"
  }
}
```

---

### 1.2 Get Roadmap by ID

Retrieve a specific roadmap.

- **URL:** `GET /api/roadmap/{roadmapId}`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "result": {
    "id": "roadmap-id",
    "name": "Roadmap Name",
    "description": "Roadmap Description",
    "nodes": [...],
    "edges": [...],
    "scope": "PRIVATE",
    "ownerId": "user-uuid"
  }
}
```

---

### 1.2b Import AI-Generated Roadmap

Create a roadmap with all nodes and edges in one call (from AI output).

- **URL:** `POST /api/roadmap/ai-generated`
- **Role:** `TEACHER`
- **Auth:** Required

**Request Body:** See `AIGeneratedRoadmapImportRequest` in [DATA_MODELS.md](./DATA_MODELS.md).

---

### 1.3 Get My Roadmaps

Get roadmaps owned by the authenticated user (with pagination).

- **URL:** `GET /api/roadmap/my-roadmap`
- **Auth:** Required

**Query Parameters:**
| Parameter | Type | Required | Default | Description |
|-----------|------|----------|---------|-------------|
| page | int | No | 1 | Page number |
| size | int | No | 10 | Page size |
| search | string | No | - | Search by name |
| creationSource | enum | No | - | Filter: MANUAL, AI_GENERATED, AI_ASSISTED |
| node | bool | No | true | Include node list in response |
| edge | bool | No | true | Include edge list in response |

**Response:**

```json
{
  "code": 200,
  "result": {
    "currentPage": 1,
    "pageSize": 10,
    "totalPage": 5,
    "totalElement": 50,
    "data": [...]
  }
}
```

---

### 1.4 Get Accessible Roadmaps

Get all roadmaps the user has access to (owned + shared).

- **URL:** `GET /api/roadmap/accessible`
- **Auth:** Required

**Query Parameters:**
| Parameter | Type | Required | Default | Description |
|-----------|------|----------|---------|-------------|
| page | int | No | 1 | Page number |
| size | int | No | 10 | Page size |
| search | string | No | - | Search by name |

---

### 1.5 Delete Roadmap

Soft delete a roadmap (owner only).

- **URL:** `DELETE /api/roadmap/{roadmapId}`
- **Auth:** Required (Owner only)

**Response:**

```json
{
  "code": 200,
  "message": "Roadmap have been deleted",
  "result": true
}
```

---

### 1.6 Update Node

Update or add a node to the roadmap.

- **URL:** `PATCH /api/roadmap/node/{roadmapId}`
- **Auth:** Required (Owner/EDIT permission)

**Request Body:**

```json
{
  "nodeId": "node-1",
  "label": "Learn Java Basics",
  "content": "Introduction to Java programming",
  "nodeType": "TOPIC",
  "resources": [],
  "style": {
    "backgroundColor": "#ffffff",
    "width": 200,
    "height": 100
  },
  "status": "PENDING"
}
```

---

### 1.7 Update Node Status

Update only the status of a node.

- **URL:** `PATCH /api/roadmap/node/status/{roadmapId}`
- **Auth:** Required

**Request Body:**

```json
{
  "nodeId": "node-1",
  "status": "IN_PROGRESS"
}
```

**Status Values:** `PENDING`, `IN_PROGRESS`, `DONE`, `SKIP`

---

### 1.8 Update Edge

Update or add an edge to the roadmap.

- **URL:** `PATCH /api/roadmap/edge/{roadmapId}`
- **Auth:** Required (Owner/EDIT permission)

**Request Body:**

```json
{
  "edgeId": "edge-1",
  "source": "node-1",
  "target": "node-2",
  "style": {
    "stroke": "#000000",
    "strokeWidth": 2
  }
}
```

---

### 1.9 Update Roadmap Info

Update roadmap metadata (name, description, category).

- **URL:** `PATCH /api/roadmap/info/{roadmapId}`
- **Auth:** Required (Owner/EDIT permission)

**Request Body:**

```json
{
  "name": "Updated Roadmap Name",
  "description": "Updated description",
  "roadmapCategoryId": "new-category-id"
}
```

---

### 1.10 Upload Media

Upload a file to a roadmap.

- **URL:** `POST /api/roadmap/media/upload/{roadmapId}`
- **Auth:** Required
- **Content-Type:** multipart/form-data

**Form Data:**

- `file`: The file to upload

**Response:**

```json
{
  "code": 200,
  "result": {
    "fileName": "uploaded-file-name.pdf",
    "fileUrl": "https://..."
  }
}
```

---

### 1.11 Download Media

Download a file from a roadmap.

- **URL:** `GET /api/roadmap/media/download/{roadmapId}/{fileName}`
- **Auth:** Required

**Response:** File stream with appropriate content-type header

---

### 1.12 Get Roadmap Permissions

Get all users who have access to a roadmap.

- **URL:** `GET /api/roadmap/{roadmapId}/permissions`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "result": [
    {
      "userId": "user-uuid-1",
      "permission": "EDIT",
      "role": "TEACHER"
    },
    {
      "userId": "user-uuid-2",
      "permission": "VIEW",
      "role": "STUDENT"
    }
  ]
}
```

---

### 1.13 Update Roadmap Image

Update the thumbnail/cover image of a roadmap.

- **URL:** `PATCH /api/roadmap/image/{roadmapId}`
- **Auth:** Required (Owner/EDIT permission)
- **Content-Type:** multipart/form-data

**Form Data:**

- `file`: Image file

---

## 2. Access Permission Management

### 2.1 Update Roadmap Scope

Change the visibility/scope of a roadmap.

- **URL:** `PATCH /api/roadmap/scope/{roadmapId}`
- **Auth:** Required (Owner only)

**Request Body:**

```json
{
  "scope": "GROUP"
}
```

**Scope Values:** `PRIVATE`, `PUBLIC`, `GROUP`

---

### 2.2 Add User Permission

Grant a user permission to access a roadmap.

- **URL:** `POST /api/roadmap/scope/user/{roadmapId}`
- **Auth:** Required (Owner only)

**Request Body:**

```json
{
  "userId": "72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7",
  "permission": "VIEW"
}
```

**Permission Values:** `VIEW`, `EDIT`

---

### 2.3 Remove User Permission

Remove a user's access to a roadmap.

- **URL:** `DELETE /api/roadmap/scope/user/{roadmapId}`
- **Auth:** Required (Owner only)

**Request Body:**

```json
{
  "userId": "72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7"
}
```

---

## 3. Role-Based Permission CRUD

Manage teachers and students on a roadmap.

### 3.1 Add Teacher

Add a user as a teacher to a roadmap.

- **URL:** `POST /api/roadmap/{roadmapId}/teachers`
- **Auth:** Required (Owner only)

**Request Body:**

```json
{
  "userId": "72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7",
  "permission": "EDIT"
}
```

**Response:**

```json
{
  "code": 200,
  "message": "Teacher added successfully",
  "result": {
    "userId": "72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7",
    "permission": "EDIT",
    "role": "TEACHER"
  }
}
```

---

### 3.2 Add Student

Add a user as a student to a roadmap.

- **URL:** `POST /api/roadmap/{roadmapId}/students`
- **Auth:** Required (Owner only)

**Request Body:**

```json
{
  "userId": "72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7",
  "permission": "VIEW"
}
```

**Response:**

```json
{
  "code": 200,
  "message": "Student added successfully",
  "result": {
    "userId": "72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7",
    "permission": "VIEW",
    "role": "STUDENT"
  }
}
```

---

### 3.3 Get Permissions by Role

Get all users with permissions, optionally filtered by role.

- **URL:** `GET /api/roadmap/{roadmapId}/permissions`
- **Auth:** Required

**Query Parameters:**
| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| role | enum | No | Filter by TEACHER or STUDENT |

**Example:** `GET /api/roadmap/{id}/permissions?role=TEACHER`

**Response:**

```json
{
  "code": 200,
  "result": [
    {
      "userId": "user-uuid-1",
      "permission": "EDIT",
      "role": "TEACHER"
    }
  ]
}
```

---

### 3.4 Update User Role

Change a user's role (e.g., promote student to teacher).

- **URL:** `PATCH /api/roadmap/{roadmapId}/permissions/{userId}/role`
- **Auth:** Required (Owner only)

**Request Body:**

```json
{
  "role": "TEACHER"
}
```

**Role Values:** `STUDENT`, `TEACHER`

**Response:**

```json
{
  "code": 200,
  "message": "User role updated successfully",
  "result": {
    "userId": "user-uuid",
    "permission": "VIEW",
    "role": "TEACHER"
  }
}
```

---

### 3.5 Remove Teacher

Remove a teacher from a roadmap.

- **URL:** `DELETE /api/roadmap/{roadmapId}/teachers/{userId}`
- **Auth:** Required (Owner only)

**Response:**

```json
{
  "code": 200,
  "message": "Teacher removed successfully",
  "result": {
    "userId": "user-uuid",
    "removed": true
  }
}
```

---

### 3.6 Remove Student

Remove a student from a roadmap.

- **URL:** `DELETE /api/roadmap/{roadmapId}/students/{userId}`
- **Auth:** Required (Owner only)

**Response:**

```json
{
  "code": 200,
  "message": "Student removed successfully",
  "result": {
    "userId": "user-uuid",
    "removed": true
  }
}
```

---

## 4. Progress Tracking

Track user progress through a roadmap.

### 4.1 Get Tracking Progress

Get all node tracking status for the current user.

- **URL:** `GET /api/roadmap-tracking-progress/{roadmapId}`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "result": {
    "roadmapId": "roadmap-uuid",
    "userId": "user-uuid",
    "nodeStatuses": [
      {
        "nodeId": "node-1",
        "status": "DONE"
      },
      {
        "nodeId": "node-2",
        "status": "IN_PROGRESS"
      }
    ],
    "progressPercentage": 45.5
  }
}
```

---

### 4.2 Get Node Status

Get the status of a specific node.

- **URL:** `GET /api/roadmap-tracking-progress/{roadmapId}/{nodeId}`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "result": {
    "nodeId": "node-1",
    "status": "IN_PROGRESS"
  }
}
```

---

### 4.3 Update Node Tracking

Update the status of a node.

- **URL:** `PATCH /api/roadmap-tracking-progress/{roadmapId}`
- **Auth:** Required

**Request Body:**

```json
{
  "nodeId": "node-1",
  "status": "DONE"
}
```

**Status Values:** `PENDING`, `IN_PROGRESS`, `DONE`, `SKIP`

---

### 4.4 Reset Progress

Reset all nodes to PENDING status.

- **URL:** `POST /api/roadmap-tracking-progress/reset/{roadmapId}`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "message": "Progress has been reset",
  "result": true
}
```

---

### 4.5 Mark All Done

Mark all nodes as DONE.

- **URL:** `POST /api/roadmap-tracking-progress/done/{roadmapId}`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "message": "All nodes marked as DONE",
  "result": true
}
```

---

## 5. Resource Management

### 5.1 Add Resource Link

Attach an external resource link to a roadmap.

- **URL:** `POST /api/roadmap/{roadmapId}/resources`
- **Auth:** Required

**Request Body:**

```json
{
  "url": "https://example.com/article",
  "title": "Helpful Article",
  "type": "LINK"
}
```

**Response:**

```json
{
  "code": 200,
  "result": {
    "id": "resource-id",
    "url": "https://example.com/article",
    "title": "Helpful Article",
    "type": "LINK",
    "addedAt": "2026-05-08T10:00:00",
    "addedBy": "user-uuid"
  }
}
```

---

### 5.2 List Resource Links

Get all resource links attached to a roadmap.

- **URL:** `GET /api/roadmap/{roadmapId}/resources`
- **Auth:** Required

**Response:** Array of `RoadmapResourceResponse` objects (same shape as above).

---

### 5.3 Remove Resource Link

Remove a resource link from a roadmap.

- **URL:** `DELETE /api/roadmap/{roadmapId}/resources/{resourceId}`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "message": "Resource removed successfully",
  "result": null
}
```

---

## Admin Endpoints

### Get Roadmaps by User ID (Admin only)

Retrieve all roadmaps belonging to a specific user.

- **URL:** `GET /api/roadmap/{userId}/roadmaps`
- **Role:** `ADMIN`
- **Auth:** Required

**Query Parameters:**
| Parameter | Type | Required | Default | Description |
|-----------|------|----------|---------|-------------|
| page | int | No | 1 | Page number |
| size | int | No | 10 | Page size |
| search | string | No | - | Search by name |
| creationSource | enum | No | - | Filter: MANUAL, AI_GENERATED, AI_ASSISTED |
| node | bool | No | false | Include node list |
| edge | bool | No | false | Include edge list |

---

## 6. Interactions — Comments & Reactions

### 6.1 Create Roadmap Comment

- **URL:** `POST /api/roadmap/{roadmapId}/comments`
- **Auth:** Required

**Request Body:**

```json
{
  "content": "Great roadmap!",
  "replyTo": "parent-comment-id (optional)"
}
```

**Response:**

```json
{
  "code": 200,
  "message": "Comment created successfully",
  "result": {
    "id": "comment-id",
    "roadmapId": "roadmap-id",
    "userId": "user-uuid",
    "content": "Great roadmap!",
    "replyTo": null,
    "createdDate": "2026-05-08T10:00:00"
  }
}
```

---

### 6.2 Create Node Comment

- **URL:** `POST /api/roadmap/{roadmapId}/nodes/{nodeId}/comments`
- **Auth:** Required

Same request/response shape as 6.1, scoped to a specific node.

---

### 6.3 Get Roadmap Comments (paginated)

- **URL:** `GET /api/roadmap/{roadmapId}/comments`
- **Auth:** Required

**Query Parameters:** `page` (default 1), `size` (default 10)

---

### 6.4 Get Node Comments (paginated)

- **URL:** `GET /api/roadmap/{roadmapId}/nodes/{nodeId}/comments`
- **Auth:** Required

**Query Parameters:** `page` (default 1), `size` (default 10)

---

### 6.5 Get Comment by ID

- **URL:** `GET /api/roadmap/comments/{commentId}`
- **Auth:** Required

---

### 6.6 Delete Comment

- **URL:** `DELETE /api/roadmap/comments/{commentId}`
- **Auth:** Required (author only)

---

### 6.7 Toggle Roadmap Reaction

Adds the reaction if not present; removes it if the same reaction already exists.

- **URL:** `POST /api/roadmap/{roadmapId}/reactions`
- **Auth:** Required

**Request Body:**

```json
{
  "content": "LIKE"
}
```

**Reaction Values:** `LIKE`, `DISLIKE`, `LOVE`, `HAHA`, `WOW`, `SAD`, `ANGRY`, `STAR`

---

### 6.8 Toggle Comment Reaction

- **URL:** `POST /api/roadmap/comments/{commentId}/reactions`
- **Auth:** Required

Same body as 6.7.

---

### 6.9 Get Roadmap Reactions

- **URL:** `GET /api/roadmap/{roadmapId}/reactions`
- **Auth:** Required

**Response:** Array of `ReactionResponse` objects.

---

### 6.10 Get Comment Reactions

- **URL:** `GET /api/roadmap/comments/{commentId}/reactions`
- **Auth:** Required

---

## 7. Notes

Each user has at most **one note per roadmap** (upsert semantics on create).

### 7.1 Create / Upsert Note

- **URL:** `POST /api/roadmap/{roadmapId}/notes`
- **Auth:** Required

**Request Body:**

```json
{
  "content": "My personal notes on this roadmap..."
}
```

**Response:**

```json
{
  "code": 200,
  "message": "Note created successfully",
  "result": {
    "id": "note-id",
    "roadmapId": "roadmap-id",
    "userId": "user-uuid",
    "content": "My personal notes...",
    "createdDate": "2026-05-08T10:00:00",
    "updatedDate": "2026-05-08T10:00:00"
  }
}
```

---

### 7.2 Get My Note

- **URL:** `GET /api/roadmap/{roadmapId}/notes`
- **Auth:** Required

---

### 7.3 Get All Notes on Roadmap (owner/editor only)

- **URL:** `GET /api/roadmap/{roadmapId}/notes/all`
- **Auth:** Required (owner or EDIT permission)

**Query Parameters:** `page` (default 1), `size` (default 10)

---

### 7.4 Update Note

- **URL:** `PATCH /api/roadmap/{roadmapId}/notes/{noteId}`
- **Auth:** Required

**Request Body:**

```json
{
  "content": "Updated notes..."
}
```

---

### 7.5 Delete Note

- **URL:** `DELETE /api/roadmap/{roadmapId}/notes/{noteId}`
- **Auth:** Required

Returns `204 No Content`.

---

## 8. Focus Tracking

Tracks focused study time per roadmap session.

### 8.1 Create Focus Session

- **URL:** `POST /api/roadmap/{roadmapId}/focus-tracking/sessions`
- **Auth:** Required

**Request Body:**

```json
{
  "focusedMinutes": 25
}
```

**Response:**

```json
{
  "code": 200,
  "message": "Focus session created",
  "result": {
    "id": "session-id",
    "roadmapId": "roadmap-id",
    "userId": "user-uuid",
    "focusedMinutes": 25,
    "createdDate": "2026-05-08T10:00:00"
  }
}
```

---

### 8.2 Update Focused Minutes

Update the focused minutes for an existing session.

- **URL:** `PATCH /api/roadmap/focus-tracking/sessions/{sessionId}`
- **Auth:** Required

**Request Body:**

```json
{
  "focusedMinutes": 50
}
```

---

### 8.3 Get My Focus Sessions (paginated)

- **URL:** `GET /api/roadmap/focus-tracking/sessions`
- **Auth:** Required

**Query Parameters:** `page` (default 1), `size` (default 10)

---

### 8.4 Get Focus Statistics

- **URL:** `GET /api/roadmap/focus-tracking/statistics`
- **Auth:** Required

**Response:**

```json
{
  "code": 200,
  "result": {
    "totalFocusedMinutes": 320,
    "totalSessions": 14,
    "averageMinutesPerSession": 22.8
  }
}
```

---

## Enums Reference

### EAccessStatusRoadmap (Scope)

| Value   | Description                     |
| ------- | ------------------------------- |
| PRIVATE | Only owner can access           |
| PUBLIC  | Anyone can view                 |
| GROUP   | Only permitted users can access |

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

---

## Error Codes

| Code | Message               |
| ---- | --------------------- |
| 1001 | Roadmap not found     |
| 1002 | Permission denied     |
| 1012 | User not found        |
| 1013 | User is not a teacher |
| 1014 | User is not a student |

---

## Standard Response Format

All responses follow this format:

```json
{
  "code": 200,
  "message": "Success message (optional)",
  "result": { ... }
}
```

**Error Response:**

```json
{
  "code": 1001,
  "message": "Roadmap not found",
  "result": null
}
```

# Roadmap Category API – Frontend Integration Guide

## 1. Overview

This document describes the roadmap category endpoints exposed by the Roadmap Category controller for frontend integration.

Roadmap categories are used when users create or update a roadmap and need to choose a category such as Backend, Frontend, DevOps, or Mobile.

---

## 2. Base Path

Controller path:

```text
/api/roadmap-category
```

Depending on your environment, the full URL may be prefixed by the service or gateway path.

Examples:

```text
http://localhost:8083/road-map/api/roadmap-category
https://api.your-domain/roadmap-service/api/roadmap-category
```

---

## 3. Authentication

All endpoints require a valid Bearer token.

Example header:

```http
Authorization: Bearer <access_token>
```

---

## 4. Role Access Matrix

| Endpoint           | Method | Teacher | Admin | Student |
| ------------------ | ------ | ------: | ----: | ------: |
| List category groups | GET    |      ✅ |    ✅ |      ❌ |
| Create/update/delete group | POST/PUT/DELETE | ❌ | ✅ | ❌ |
| Get all categories | GET    |      ✅ |    ✅ |      ❌ |
| Get category by id | GET    |      ✅ |    ✅ |      ❌ |
| Create category    | POST   |      ❌ |    ✅ |      ❌ |
| Update category    | PUT    |      ❌ |    ✅ |      ❌ |
| Delete category    | DELETE |      ❌ |    ✅ |      ❌ |

---

## 5. Standard Response Format

The controller wraps all responses in the same structure:

```json
{
  "code": 1000,
  "message": "Success message",
  "result": {}
}
```

### Fields

- `code`: application response code
- `message`: human-readable status message
- `result`: actual payload returned by the API

---

## 6. Data Models

### 6.1 Roadmap Category Response

```json
{
  "id": "67f0a123bcde4567890f1111",
  "name": "Backend",
  "description": "Roadmaps related to backend engineering",
  "groupId": "group-1",
  "groupName": "Information Technology"
}
```

### 6.2 Create or Update Request

```json
{
  "name": "Backend",
  "description": "Roadmaps related to backend engineering",
  "groupId": "group-1"
}
```

### Validation Rules

- `name` is required and cannot be blank
- `description` is required and cannot be blank
- `groupId` is required for create/update and must refer to an active group

### Category groups

- `GET /api/roadmap-category/groups` lists active groups and their category counts. Legacy categories appear under `Chưa phân nhóm` with the synthetic ID `__ungrouped__`.
- `POST /api/roadmap-category/groups` creates `{ "name": "Information Technology" }` (ADMIN only).
- `PUT /api/roadmap-category/groups/{id}` renames a group (ADMIN only).
- `DELETE /api/roadmap-category/groups/{id}` soft-deletes an empty group. The server rejects deletion while active categories reference it.

---

## 7. Endpoints

## 7.1 Get all roadmap categories

Returns all active categories.

- Method: `GET`
- URL: `/api/roadmap-category`
- Roles: `TEACHER`, `ADMIN`

### Example request

```http
GET /api/roadmap-category HTTP/1.1
Authorization: Bearer <access_token>
```

### Example success response

```json
{
  "code": 1000,
  "message": "Get all roadmap categories successfully",
  "result": [
    {
      "id": "cat-1",
      "name": "Backend",
      "description": "Backend development roadmap",
      "groupId": "group-1",
      "groupName": "Information Technology"
    },
    {
      "id": "cat-2",
      "name": "Frontend",
      "description": "Frontend development roadmap",
      "groupId": "group-1",
      "groupName": "Information Technology"
    }
  ]
}
```

### Frontend usage

Use this endpoint together with `GET /api/roadmap-category/groups` to populate:

- roadmap creation dropdowns
- roadmap edit forms
- category filter menus

---

## 7.2 Get roadmap category by id

Returns a single active category by id.

- Method: `GET`
- URL: `/api/roadmap-category/{roadmapCategoryId}`
- Roles: `TEACHER`, `ADMIN`

### Example request

```http
GET /api/roadmap-category/cat-1 HTTP/1.1
Authorization: Bearer <access_token>
```

### Example success response

```json
{
  "code": 1000,
  "message": "Get roadmap category successfully",
  "result": {
    "id": "cat-1",
    "name": "Backend",
    "description": "Backend development roadmap",
    "groupId": "group-1",
    "groupName": "Information Technology"
  }
}
```

---

## 7.3 Create roadmap category

Creates a new category.

- Method: `POST`
- URL: `/api/roadmap-category`
- Roles: `ADMIN`
- Content-Type: `application/json`

### Example request

```http
POST /api/roadmap-category HTTP/1.1
Authorization: Bearer <access_token>
Content-Type: application/json
```

```json
{
  "name": "DevOps",
  "description": "Roadmaps for deployment, cloud, and CI/CD",
  "groupId": "group-1"
}
```

### Example success response

```json
{
  "code": 1000,
  "message": "Create roadmap category successfully",
  "result": true
}
```

### Frontend note

Only show the create form if the logged-in user has the `ADMIN` role.

---

## 7.4 Update roadmap category

Updates the category name and description.

- Method: `PUT`
- URL: `/api/roadmap-category/{roadmapCategoryId}`
- Roles: `ADMIN`
- Content-Type: `application/json`

### Example request

```http
PUT /api/roadmap-category/cat-1 HTTP/1.1
Authorization: Bearer <access_token>
Content-Type: application/json
```

```json
{
  "name": "Backend Engineering",
  "description": "Updated backend learning roadmaps",
  "groupId": "group-1"
}
```

### Example success response

```json
{
  "code": 1000,
  "message": "Update roadmap category successfully",
  "result": {
    "id": "cat-1",
    "name": "Backend Engineering",
    "description": "Updated backend learning roadmaps",
    "groupId": "group-1",
    "groupName": "Information Technology"
  }
}
```

### Frontend note

Use this endpoint in the admin category edit modal or settings page.

---

## 7.5 Delete roadmap category

Soft-deletes a category. Deleted categories should no longer appear in the list API.

- Method: `DELETE`
- URL: `/api/roadmap-category/{roadmapCategoryId}`
- Roles: `ADMIN`

### Example request

```http
DELETE /api/roadmap-category/cat-1 HTTP/1.1
Authorization: Bearer <access_token>
```

### Example success response

```json
{
  "code": 1000,
  "message": "Delete roadmap category successfully",
  "result": true
}
```

### Frontend note

After successful delete:

1. remove the item from the current UI list, or
2. refetch the category list

---

## 8. Error Handling

### Common cases

#### 401 Unauthorized

Token is missing or invalid.

#### 403 Forbidden

The user does not have permission for the endpoint.

Expected cases:

- student trying to read categories
- teacher trying to create, update, or delete categories

#### 400 Bad Request

Occurs when:

- the category id does not exist
- request body is invalid
- required fields are blank

---

## 9. Suggested Frontend Integration Flow

### For teachers

- call both the group and category list APIs when opening roadmap create or edit screens
- render categories grouped by group name and keep the selected `roadmapCategoryId`
- do not show management buttons such as create, edit, or delete

### For admins

- call the same list API for display
- optionally call create, update, and delete APIs from the admin settings page
- refresh the list after each successful mutation

---

## 10. Example TypeScript Interfaces

```ts
export interface ApiResponse<T> {
  code: number;
  message: string;
  result: T;
}

export interface RoadmapCategoryResponse {
  id: string;
  name: string;
  description: string;
  groupId: string;
  groupName: string;
}

export interface RoadmapCategoryRequest {
  name: string;
  description: string;
  groupId: string;
}

export interface RoadmapCategoryGroupResponse {
  id: string;
  name: string;
  categoryCount: number;
}
```

---

## 11. Recommended Frontend API Helpers

```ts
const BASE_URL = '/api/roadmap-category';

export const getRoadmapCategories = () => api.get(BASE_URL);
export const getRoadmapCategoryById = (id: string) =>
  api.get(`${BASE_URL}/${id}`);
export const createRoadmapCategory = (payload: RoadmapCategoryRequest) =>
  api.post(BASE_URL, payload);
export const updateRoadmapCategory = (
  id: string,
  payload: RoadmapCategoryRequest,
) => api.put(`${BASE_URL}/${id}`, payload);
export const deleteRoadmapCategory = (id: string) =>
  api.delete(`${BASE_URL}/${id}`);
```

---

## 12. Summary

For frontend integration:

- teachers and admins can read categories
- only admins can manage categories
- all responses use the shared `ApiResponse` wrapper
- deleted categories are hidden from normal listing results

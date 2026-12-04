# C1 class API

D07 confirmed 2026-10-22: students join explicitly using a code or link; both carry the same random UUID invitation credential. Direct addition and email invitations are not part of C1. Students can leave and rejoin; removing a student revokes current membership, but is not a ban.

Gateway prefix: `/roadmap/api/classes`; direct service prefix: `/road-map/api/classes`. All calls require a JWT via the existing gateway. Responses use `{code: 1000, result: ...}`. Never supply ownerId/student identity from the frontend.

| Method | Path after prefix | Role | Behavior |
| --- | --- | --- | --- |
| GET | `/` | Teacher/student | Own or enrolled classes only |
| POST | `/` | Teacher | Create `{name, description?}`; 201 |
| GET | `/{classId}` | Owner/member | Class with roster |
| PUT | `/{classId}` | Owning teacher | Edit `{name, description?}` |
| POST | `/invitations/preview` | Student | `{code}`; name, description, joined only |
| POST | `/join` | Student | `{code}`; idempotent enrollment |
| DELETE | `/{classId}/membership` | Student | Leave own membership |
| DELETE | `/{classId}/students/{studentId}` | Owning teacher | Remove student |

`classId` is stable and independent of `joinCode`. Only owner responses contain `joinCode`. Lists omit rosters; details include `students: [{userId, displayName, joinedAt}]`. Names must be nonblank and at most 200 characters; descriptions at most 2000. Invalid input returns 400, missing authentication 401, access denial 403, absent class/invitation 404 (codes 1031/1032).

The frontend invitation route is `/classes/join?code=<joinCode>`. Opening the link previews the class; it does not enroll until the student confirms. Keep invitation credentials private. Student display names are JWT snapshots at enrollment.

Membership writes use single-document conditional MongoDB updates. Repeated/concurrent joins do not duplicate users; editing metadata cannot overwrite the roster. Owner/member authorization does not grant access to the class's future roadmap allocations: C2 will define that contract.

Tests: `mvn -Dtest=ClassControllerTest,ClassServiceIntegrationTest,ClassApiIntegrationTest test`. Set `C1_TEST_MONGO_URI` to an isolated MongoDB test server to enable persistence and API integration tests. Each persistence test uses and drops only its own randomly named `c1_test_*` database. Without the variable those tests are skipped; controller tests still run.

## Soạn và giao assignment

Các API sau dùng tiền tố `/{classId}/allocations/{allocationId}/assignments` và chỉ dành cho giáo viên chủ lớp. `GET /compose` trả `destination: {className, roadmapId, roadmapName, audience}` và `drafts: [{id, revision, content}]`. `content` gồm `title`, `description`, `type` (`TEXT_SUBMISSION` hoặc `FILE_UPLOAD`) và `deadlineAt` (ISO-8601 UTC hoặc null).

`POST /drafts` nhận `{content}` khi lưu lần đầu, hoặc `{draftId, revision, content}` khi sửa. `POST /publish` dùng cùng payload và thêm UUID `requestId`. Bài, placement cấp roadmap, hạn theo vị trí và việc đóng draft được ghi trong một giao dịch. Phản hồi mẫu: `{"code":1000,"result":{"assignmentId":"asset-id","allocationId":"allocation-id","logicalActivityId":"activity-id","effectiveDeadlineAt":"2030-01-01T00:00:00Z"}}`. Gửi lại cùng nội dung với cùng ID trả kết quả cũ. Revision cũ hoặc dùng lại ID với nội dung khác trả 409.

Danh sách assignment giáo viên theo allocation trả `assignmentSource` là `CLASS_PLACEMENT`, `PUBLISHED_ROADMAP` hoặc `LEGACY`. Bản nháp chỉ xuất hiện qua `/compose`, và học sinh tiếp tục truy cập bài đã giao qua allocation và logical activity. Với bài từ thư viện, tiếp tục dùng `POST /{classId}/allocations/{allocationId}/activities` với asset đã Publish.

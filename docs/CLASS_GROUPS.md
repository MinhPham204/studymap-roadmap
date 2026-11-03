# Class groups (C2 tasks 1.1–1.2)

Authenticated endpoints use the existing gateway prefix `/roadmap` and the standard ApiResponse envelope (`code: 1000`, `result`). Caller identity always comes from JWT.

| Method | Backend path | Access and behavior |
| --- | --- | --- |
| GET | `/api/classes/{classId}/groups` | Owner sees all groups. Current students see only groups they belong to. Outsiders receive 403. |
| POST | `/api/classes/{classId}/groups` | Owning TEACHER only; create and return group (201). |
| PUT | `/api/classes/{classId}/groups/{groupId}` | Owning TEACHER only; replace name and complete member selection (200). |
| DELETE | `/api/classes/{classId}/groups/{groupId}` | Owning TEACHER only; delete group (200). |

POST/PUT body: `{"name":"Team One","studentIds":["student-1","student-2"]}`. Name is required, trimmed, at most 200 characters. `studentIds` is required (empty allowed), at most 1000 entries; blank/null IDs and IDs outside the current class roster are rejected. Duplicate IDs are collapsed. Users cannot supply ownership, class association or enrollment timestamps. Edits replace the selected membership list, so the latest accepted edit wins.

Response: `{groupId,classId,name,members:[{userId,displayName,joinedAt}],createdAt,updatedAt}`. No invitation credential is included. Member names and enrollment timestamps come from the current class roster.

Groups persist in `ClassGroup`, separately from `Classroom`. Reads and writes validate the parent class. Looking up a group through another class cannot read, edit, move or delete it: updates/deletes filter both groupId and classId. Missing or mismatched group IDs return 404/code 1033. A non-roster member returns 400/code 1034. Invalid input returns 400; invalid role or ownership returns 403; no authentication returns 401.

Stored memberships are bound to userId and an internal enrollmentId, and reads intersect them with current enrollment. Existing C1 records without enrollmentId use their enrollment timestamp until that enrollment ends; new joins always get a fresh UUID. The internal ID is not exposed in JSON. A leave/removal revokes group visibility immediately; a later rejoin does not reactivate old group membership, even with identical timestamps. The owner must select the student again. Stale stored entries confer no access even if a group mutation races with departure. There is no allocation access endpoint in this delivery; future allocation authorization must reuse this current-enrollment rule.

## Verification

With Docker and `memap-mongo` running, from the project root:

```powershell
docker build --target builder -t studymap-c2-tests ./roadmap-service
docker run --rm --network container:memap-mongo -e C1_TEST_MONGO_URI=mongodb://localhost:27017 studymap-c2-tests mvn -B -ntp '-Dtest=ClassControllerTest,ClassServiceIntegrationTest,ClassApiIntegrationTest,ClassGroupApiIntegrationTest' test
```

The group integration suite runs actual Spring MVC, JWT role checks, service and MongoDB. Only its randomly named `c2_test_groups_*` database is dropped. Without `C1_TEST_MONGO_URI`, integration tests are skipped, which is not acceptance evidence. See root `ACCEPTANCE_C2.md` for actual results and UI demo steps.

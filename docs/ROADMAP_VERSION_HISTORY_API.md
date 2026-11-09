# Allocation version history API

## Current Draft/Published API additions

These routes expose the single current Published snapshot and the independent editable Draft. New class allocations use `roadmapId`; `roadmapVersionId` remains only for legacy evidence and compatibility reads.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/roadmap/{roadmapId}/published` | Read the current learner-facing Published snapshot, including roadmap activity attachments. |
| `GET` | `/api/roadmap/{roadmapId}/draft` | Read the teacher's independent Draft checkpoint. |
| `POST` | `/api/roadmap/{roadmapId}/draft/attachments` | Attach an existing teacher-owned Quiz, Assignment, or Flashcard asset to a node in the Draft. New attachments require `scope=NODE` and a current Draft `nodeId`; legacy ROADMAP attachments remain readable but cannot be created through this route. |
| `POST` | `/api/roadmap/{roadmapId}/publish` | Publish the durable Draft checkpoint; writes a current Published snapshot and compact change/outbox event. |
| `PATCH` | `/api/roadmap/{roadmapId}/published/attachments/{logicalActivityId}` | Replace exactly one shared Published asset using expected Published event and old asset identity; Draft and other attachments are not written. |
| `POST` | `/api/roadmap/{roadmapId}/duplicate` | Create a separate roadmap from the current Published snapshot or saved Draft. |
| `POST` | `/api/classes/{classId}/allocations/{allocationId}/activities` | Add an allocation-private Quiz, Assignment, or Flashcard placement at a node in current Published; new placements require `scope=NODE` and a current Published `nodeId`. |
| `POST` | `/api/v1/content-library/assets` | Create a standalone Quiz, Assignment, or Flashcard asset already listed in the teacher's library; it is not attached until the teacher chooses a Draft or class node. |
| `GET` | `/api/v1/content-library/assets?type=QUIZ&query=...&page=0&size=50` | Search and page through owner-only listed assets; legacy records missing `library_listed` remain listed. Responses contain summaries, not questions or answers. |
| `PUT` | `/api/v1/content-library/assets/{type}/{assetId}/listed` | Change only the owner's library catalog state; existing attachments, placements and evidence are unchanged. |
| `GET` | `/api/classes/{classId}/allocations/{allocationId}/activities/teacher` | List private placements for the class owner. |
| `GET` | `/api/classes/{classId}/allocations/{allocationId}/activities/student` | List placements only for a learner who is a member of that allocation's class. |

Attachment request example:

```json
{
  "scope": "NODE",
  "nodeId": "<draft-node-id>",
  "assetType": "QUIZ",
  "assetId": "<teacher-owned-quiz-id>",
  "position": 0
}
```

Attaching an existing asset only changes Draft. It does not update Published or create a class allocation. Asset creation in the same operation, Published attachment patching, redo handling, and learner notifications are separate work and are not implied by these routes.

Class activity placements are stored separately from roadmap Draft/Published and are scoped by `allocationId`; they do not affect other classes using the same roadmap. The current API can create and list placements. Replacement/override mutation, node-removal review during Publish, and learner activity delivery integration remain follow-up implementation work.

Published attachment patch request example:

```json
{
  "requestId": "<unique-retry-id>",
  "expectedPublishEventId": "<current-publish-event-id>",
  "expectedAssetId": "<currently-attached-asset-id>",
  "assetType": "QUIZ",
  "newAssetId": "<teacher-owned-copy-id>"
}
```

The operation changes the current Published event and the selected attachment in one compare-and-set write. It also stores an idempotent outbox entry in that write. The outbox is mirrored to `RoadmapPublishEvent` after commit/recovered by the pending-event worker. This currently does not notify students or change their quiz/assignment discovery queries; those integrations remain pending.

The new path does not select a Published version for an allocation. Historical version endpoints below are compatibility/history reads and must not be used to choose the class's current learning content.

These endpoints are implemented by `ClassRoadmapAllocationController` in `roadmap-service`.

## Routes

Base path: `/api/classes/{classId}/allocations`

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/{allocationId}/history` | List version changes recorded for this allocation and version identities referenced by the caller's learning evidence. |
| `GET` | `/{allocationId}/history/{roadmapVersionId}` | Read the Published snapshot for an allowed allocation/evidence version. |
| `GET` | `/api/roadmap-tracking-progress/{roadmapId}?allocationId={allocationId}&roadmapVersionId={roadmapVersionId}` | Read the current learner's progress for exactly that allocation and version. |

The current class owner may read allocation history and snapshots. A learner must still be a member of the class. A learner may open a version recorded in that allocation's history or referenced by their own quiz attempt/assignment submission. Progress is always filtered by the authenticated learner, allocation, roadmap, and requested version. These read routes do not update allocation or progress.

## Legacy records

An allocation with a current `roadmapVersionId` but no recorded history returns a `LEGACY_BASELINE` entry for that known current identity and sets `legacyVersionUnknown: true`. The baseline entry has no fabricated timestamp or actor. It does not infer earlier assignments from the order of Published versions. Versioned quiz attempts/submissions can add `LEARNING_EVIDENCE` entries, but legacy evidence without `roadmapVersionId` remains unknown. Reads do not backfill or mutate old records.

A version ID absent from the allocation history and the permitted learner evidence is denied. A missing historical Published snapshot returns the service's normal not-found response; callers should not silently substitute the current version.

## Quiz and assignment continuation

The active quiz-attempt lookup accepts `roadmapVersionId` together with `allocationId` to find an existing in-progress attempt for that exact version. The attempt ID route remains owner-checked and validates the learner's active class membership and allocation history before returning saved answers/state. It does not create a new attempt.

The student assignment workspace accepts `allocationId` and optional `roadmapVersionId`. Historical reads are limited to assignments for that allocation and version; only a learner's own saved submission is joined. Submitting into an old version requires an existing unsubmitted submission. A new old-version submission and edits to submitted/graded work are rejected. The assignment's saved allocation/version identity is preserved.

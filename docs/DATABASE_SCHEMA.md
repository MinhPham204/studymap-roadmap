# Database Schema Reference

This service stores its primary data in **MongoDB**. Because MongoDB is document-based, the schema is defined by Java entities and embedded subdocuments rather than SQL tables.

> **Authority note:** this document is derived from the current source code in `src/main/java`. If older docs conflict with this file, the code should be treated as the source of truth.

---

## 1. Storage Overview

| Area             | Persistence | Main collections                                                                           |
| ---------------- | ----------- | ------------------------------------------------------------------------------------------ |
| Roadmap domain   | MongoDB     | `RoadMap`, `RoadMapCategory`, `NodeProgressTracking`, `RoadmapNote`, `Comment`, `Reaction` |
| Learning domain  | MongoDB     | `Assignment`, `AssignmentSubmission`, `Quiz`, `Question`, `QuizAttempt`                    |
| Realtime / cache | Redis       | Streams and cache keys only, **not** part of the primary database schema                   |

---

## 2. Common Base Fields

### 2.1 `BaseDocument` (roadmap module)

Used by `RoadMap`, `RoadMapCategory`, `NodeProgressTracking`, `RoadmapNote`, `Comment`, and `Reaction`.

| Property      | Stored field   | Type      | Description                       |
| ------------- | -------------- | --------- | --------------------------------- |
| `id`          | `id`           | `string`  | Mongo document id                 |
| `createdDate` | `created_date` | `Date`    | Auto-set when created             |
| `updatedDate` | `updated_date` | `Date`    | Auto-set when modified            |
| `isDeleted`   | `is_deleted`   | `boolean` | Soft-delete flag, default `false` |

### 2.2 `BaseModel` (learning module)

Used by `Assignment`, `AssignmentSubmission`, `Quiz`, `Question`, `Option`, `AttemptAnswer`, and `QuizAttempt`.

| Property    | Stored field | Type            | Description                       |
| ----------- | ------------ | --------------- | --------------------------------- |
| `id`        | `id`         | `string`        | Mongo document id                 |
| `createdAt` | `created_at` | `LocalDateTime` | Auto-set when created             |
| `updatedAt` | `updated_at` | `LocalDateTime` | Auto-set when modified            |
| `deleted`   | `deleted`    | `boolean`       | Soft-delete flag, default `false` |
| `deletedAt` | `deleted_at` | `LocalDateTime` | Soft-delete timestamp             |
| `deletedBy` | `deleted_by` | `string`        | User who deleted the record       |

---

## 3. Relationship Overview

```mermaid
erDiagram
    RoadMapCategory ||--o{ RoadMap : categorizes
    RoadMap ||--o{ NodeProgressTracking : tracks
    RoadMap ||--o{ RoadmapNote : stores
    RoadMap ||--o{ Comment : receives
    Comment ||--o{ Comment : replies_to
    RoadMap ||--o{ Reaction : receives
    Comment ||--o{ Reaction : receives
    RoadMap ||--o{ Assignment : has
    Assignment ||--o{ AssignmentSubmission : receives
    RoadMap ||--o{ Quiz : has
    Quiz ||--o{ Question : contains
    Quiz ||--o{ QuizAttempt : produces
```

### Reference style used in the codebase

- **DBRef:** `RoadMap.category -> RoadMapCategory`
- **String foreign keys:** `roadmapId`, `teacherId`, `studentId`, `commentId`, `assignmentId`, `quizId`
- **Embedded subdocuments:** `RoadMap.nodes`, `RoadMap.edges`, `RoadMap.permissions`, `RoadMap.resources`, `Question.options`, `QuizAttempt.answers`

---

## 4. Collections

### 4.1 `RoadMapCategory` collection

**Collection name:** `RoadMapCategory`

| Property      | Stored field   | Type      | Notes               |
| ------------- | -------------- | --------- | ------------------- |
| `id`          | `id`           | `string`  | From `BaseDocument` |
| `name`        | `name`         | `string`  | **Unique index**    |
| `description` | `description`  | `string`  | Optional            |
| `createdDate` | `created_date` | `Date`    | Audit field         |
| `updatedDate` | `updated_date` | `Date`    | Audit field         |
| `isDeleted`   | `is_deleted`   | `boolean` | Soft delete         |

**Indexes**

- Unique index on `name`

---

### 4.2 `RoadMap` collection

**Collection name:** `RoadMap`

| Property         | Stored field     | Type            | Notes                                   |
| ---------------- | ---------------- | --------------- | --------------------------------------- |
| `id`             | `id`             | `string`        | From `BaseDocument`                     |
| `ownerId`        | `ownerId`        | `string`        | Roadmap owner user id                   |
| `name`           | `name`           | `string`        | Display name                            |
| `description`    | `description`    | `string`        | Free text description                   |
| `nodes`          | `nodes`          | `array<object>` | Embedded roadmap nodes                  |
| `edges`          | `edges`          | `array<object>` | Embedded roadmap edges                  |
| `scope`          | `scope`          | `enum`          | Current code values: `GROUP`, `ALL`     |
| `permissions`    | `permissions`    | `array<object>` | Embedded access rules                   |
| `imageUrl`       | `imageUrl`       | `string`        | Default `""`                            |
| `creationSource` | `creationSource` | `enum`          | `MANUAL`, `AI_GENERATED`, `AI_ASSISTED` |
| `category`       | `category`       | `DBRef`         | Reference to `RoadMapCategory`          |
| `resources`      | `resources`      | `array<object>` | Extra roadmap resources                 |
| `createdDate`    | `created_date`   | `Date`          | Audit field                             |
| `updatedDate`    | `updated_date`   | `Date`          | Audit field                             |
| `isDeleted`      | `is_deleted`     | `boolean`       | Soft delete                             |

**Embedded subdocuments in `RoadMap`**

#### `Node`

| Field       | Type            | Notes                            |
| ----------- | --------------- | -------------------------------- |
| `nodeId`    | `string`        | Client-generated node identifier |
| `label`     | `string`        | Node title                       |
| `content`   | `string`        | Node body/content                |
| `nodeType`  | `enum`          | `NO_TOPIC_NODE`, `TOPIC_NODE`    |
| `resources` | `array<object>` | Embedded `ResourceNode` items    |
| `style`     | `object`        | Arbitrary UI metadata            |

#### `ResourceNode`

| Field   | Type     | Notes          |
| ------- | -------- | -------------- |
| `title` | `string` | Resource title |
| `url`   | `string` | Resource URL   |

#### `Edge`

| Field    | Type     | Notes                    |
| -------- | -------- | ------------------------ |
| `edgeId` | `string` | Client-generated edge id |
| `source` | `string` | Source node id           |
| `target` | `string` | Target node id           |
| `style`  | `object` | Arbitrary UI metadata    |

#### `RoadMapAccessPermission`

| Field        | Type     | Notes                           |
| ------------ | -------- | ------------------------------- |
| `userId`     | `string` | User id                         |
| `permission` | `enum`   | `VIEW`, `EDIT`, `OWNER`         |
| `role`       | `enum`   | `STUDENT`, `TEACHER`, or `null` |

#### `RoadmapResource`

| Field     | Type     | Notes                    |
| --------- | -------- | ------------------------ |
| `id`      | `string` | Resource id              |
| `url`     | `string` | Resource URL             |
| `title`   | `string` | Display title            |
| `type`    | `string` | Resource type/category   |
| `addedAt` | `Date`   | When it was attached     |
| `addedBy` | `string` | User id that attached it |

**Index note**

- No custom secondary indexes are declared on `RoadMap` in the current entity class.

---

### 4.3 `NodeProgressTracking` collection

**Collection name:** `NodeProgressTracking`

| Property         | Stored field     | Type      | Notes                                    |
| ---------------- | ---------------- | --------- | ---------------------------------------- |
| `id`             | `id`             | `string`  | From `BaseDocument`                      |
| `nodeId`         | `nodeId`         | `string`  | Roadmap node identifier                  |
| `roadmapId`      | `roadmapId`      | `string`  | Parent roadmap id                        |
| `userId`         | `userId`         | `string`  | Learner/user id                          |
| `trackingStatus` | `trackingStatus` | `enum`    | `PENDING`, `IN_PROGRESS`, `DONE`, `SKIP` |
| `createdDate`    | `created_date`   | `Date`    | Audit field                              |
| `updatedDate`    | `updated_date`   | `Date`    | Audit field                              |
| `isDeleted`      | `is_deleted`     | `boolean` | Soft delete                              |

**Index note**

- No custom secondary indexes are declared in the current entity class.

---

### 4.4 `RoadmapNote` collection

**Collection name:** `RoadmapNote`

| Property      | Stored field   | Type      | Notes               |
| ------------- | -------------- | --------- | ------------------- |
| `id`          | `id`           | `string`  | From `BaseDocument` |
| `roadmapId`   | `roadmap_id`   | `string`  | Indexed             |
| `userId`      | `user_id`      | `string`  | Indexed             |
| `content`     | `content`      | `string`  | Max 50,000 chars    |
| `createdDate` | `created_date` | `Date`    | Audit field         |
| `updatedDate` | `updated_date` | `Date`    | Audit field         |
| `isDeleted`   | `is_deleted`   | `boolean` | Soft delete         |

**Declared indexes**

- `idx_roadmap_note_user_unique`: unique `{ roadmapId: 1, userId: 1 }`
- `idx_roadmap_note_list`: `{ roadmapId: 1, is_deleted: 1, created_date: -1 }`

---

### 4.5 `Comment` collection

**Collection name:** `Comment`

| Property      | Stored field   | Type      | Notes                              |
| ------------- | -------------- | --------- | ---------------------------------- |
| `id`          | `id`           | `string`  | From `BaseDocument`                |
| `roadmapId`   | `roadmapId`    | `string`  | Parent roadmap id                  |
| `nodeId`      | `nodeId`       | `string`  | Optional node-level comment target |
| `replyTo`     | `replyTo`      | `string`  | Optional parent comment id         |
| `userId`      | `userId`       | `string`  | Author id                          |
| `content`     | `content`      | `string`  | Comment body                       |
| `createdDate` | `created_date` | `Date`    | Audit field                        |
| `updatedDate` | `updated_date` | `Date`    | Audit field                        |
| `isDeleted`   | `is_deleted`   | `boolean` | Soft delete                        |

**Declared indexes**

- `idx_comment_roadmap_active_created`: `{ roadmapId: 1, is_deleted: 1, created_date: 1 }`
- `idx_comment_node_active_created`: `{ roadmapId: 1, nodeId: 1, is_deleted: 1, created_date: 1 }`

---

### 4.6 `Reaction` collection

**Collection name:** `Reaction`

| Property      | Stored field   | Type      | Notes                                                            |
| ------------- | -------------- | --------- | ---------------------------------------------------------------- |
| `id`          | `id`           | `string`  | From `BaseDocument`                                              |
| `userId`      | `userId`       | `string`  | Reacting user id                                                 |
| `content`     | `content`      | `enum`    | `LIKE`, `DISLIKE`, `LOVE`, `HAHA`, `WOW`, `SAD`, `ANGRY`, `STAR` |
| `roadmapId`   | `roadmapId`    | `string`  | Optional roadmap target                                          |
| `commentId`   | `commentId`    | `string`  | Optional comment target                                          |
| `createdDate` | `created_date` | `Date`    | Audit field                                                      |
| `updatedDate` | `updated_date` | `Date`    | Audit field                                                      |
| `isDeleted`   | `is_deleted`   | `boolean` | Soft delete                                                      |

**Declared indexes**

- `idx_reaction_roadmap_active_created`: `{ roadmapId: 1, is_deleted: 1, created_date: 1 }`
- `idx_reaction_comment_active_created`: `{ commentId: 1, is_deleted: 1, created_date: 1 }`
- `ux_reaction_user_roadmap`: unique sparse `{ userId: 1, roadmapId: 1 }`
- `ux_reaction_user_comment`: unique sparse `{ userId: 1, commentId: 1 }`

---

### 4.7 `Assignment` collection

**Collection name:** `Assignment`

| Property      | Stored field  | Type            | Notes                            |
| ------------- | ------------- | --------------- | -------------------------------- |
| `id`          | `id`          | `string`        | From `BaseModel`                 |
| `roadmapId`   | `roadmap_id`  | `string`        | Indexed                          |
| `teacherId`   | `teacher_id`  | `string`        | Teacher/creator id               |
| `title`       | `title`       | `string`        | Assignment title                 |
| `description` | `description` | `string`        | Optional body                    |
| `type`        | `type`        | `enum`          | `FILE_UPLOAD`, `TEXT_SUBMISSION` |
| `visible`     | `visible`     | `boolean`       | Default `false`                  |
| `startDate`   | `start_date`  | `Date`          | Availability start               |
| `endDate`     | `end_date`    | `Date`          | Due/end date                     |
| `fileUrl`     | `file_url`    | `string`        | Optional attachment              |
| `createdAt`   | `created_at`  | `LocalDateTime` | Audit field                      |
| `updatedAt`   | `updated_at`  | `LocalDateTime` | Audit field                      |
| `deleted`     | `deleted`     | `boolean`       | Soft delete                      |
| `deletedAt`   | `deleted_at`  | `LocalDateTime` | Soft-delete timestamp            |
| `deletedBy`   | `deleted_by`  | `string`        | Soft-delete actor                |

**Declared indexes**

- `idx_assignment_roadmap_list`: `{ roadmap_id: 1, is_deleted: 1, created_date: -1 }`
- `idx_assignment_teacher_list`: `{ teacher_id: 1, is_deleted: 1, created_date: -1 }`

> **Note:** the declared index definitions use `is_deleted` / `created_date`, while `BaseModel` stores `deleted` / `created_at`.

---

### 4.8 `AssignmentSubmission` collection

**Collection name:** `AssignmentSubmission`

| Property         | Stored field    | Type            | Notes                                      |
| ---------------- | --------------- | --------------- | ------------------------------------------ |
| `id`             | `id`            | `string`        | From `BaseModel`                           |
| `assignmentId`   | `assignment_id` | `string`        | Indexed                                    |
| `roadmapId`      | `roadmap_id`    | `string`        | Parent roadmap id                          |
| `studentId`      | `student_id`    | `string`        | Student id                                 |
| `studentName`    | `student_name`  | `string`        | Display name                               |
| `textContent`    | `text_content`  | `string`        | Submission text                            |
| `fileIds`        | `file_ids`      | `array<string>` | Canonical file-service IDs for attachments |
| `legacyFileUrls` | `file_urls`     | `array<string>` | Legacy URL fallback during transition      |
| `status`         | `status`        | `enum`          | `PENDING`, `GRADED`                        |
| `grade`          | `grade`         | `integer`       | Optional score                             |
| `feedback`       | `feedback`      | `string`        | Teacher feedback                           |
| `submittedAt`    | `submitted_at`  | `Date`          | Submission timestamp                       |
| `createdAt`      | `created_at`    | `LocalDateTime` | Audit field                                |
| `updatedAt`      | `updated_at`    | `LocalDateTime` | Audit field                                |
| `deleted`        | `deleted`       | `boolean`       | Soft delete                                |
| `deletedAt`      | `deleted_at`    | `LocalDateTime` | Soft-delete timestamp                      |
| `deletedBy`      | `deleted_by`    | `string`        | Soft-delete actor                          |

**Declared indexes**

- `idx_submission_assignment_student_unique`: unique `{ assignment_id: 1, student_id: 1 }`
- `idx_submission_assignment_list`: `{ assignment_id: 1, is_deleted: 1, submitted_at: -1 }`

---

### 4.9 `Quiz` collection

**Collection name:** `Quiz`

| Property          | Stored field       | Type            | Notes                         |
| ----------------- | ------------------ | --------------- | ----------------------------- |
| `id`              | `id`               | `string`        | From `BaseModel`              |
| `title`           | `title`            | `string`        | Quiz title                    |
| `description`     | `description`      | `string`        | Quiz description              |
| `teacherId`       | `teacher_id`       | `string`        | Teacher/creator id            |
| `roadmapId`       | `roadmap_id`       | `string`        | Parent roadmap id             |
| `visible`         | `visible`          | `boolean`       | Default `true`                |
| `startDate`       | `start_date`       | `LocalDateTime` | Availability start            |
| `endDate`         | `end_date`         | `LocalDateTime` | Availability end              |
| `durationMinutes` | `duration_minutes` | `integer`       | Time limit                    |
| `maxAttempts`     | `max_attempts`     | `integer`       | Max attempts per student      |
| `questions`       | `questions`        | `array<object>` | Embedded `Question` snapshots |
| `createdAt`       | `created_at`       | `LocalDateTime` | Audit field                   |
| `updatedAt`       | `updated_at`       | `LocalDateTime` | Audit field                   |
| `deleted`         | `deleted`          | `boolean`       | Soft delete                   |
| `deletedAt`       | `deleted_at`       | `LocalDateTime` | Soft-delete timestamp         |
| `deletedBy`       | `deleted_by`       | `string`        | Soft-delete actor             |

**Declared indexes**

- `idx_quiz_teacher`: `{ teacher_id: 1, deleted: 1, created_at: -1 }`
- `idx_quiz_roadmap`: `{ roadmap_id: 1, visible: 1, deleted: 1 }`

---

### 4.10 `Question` collection

**Collection name:** `Question`

| Property        | Stored field     | Type            | Notes                                           |
| --------------- | ---------------- | --------------- | ----------------------------------------------- |
| `id`            | `id`             | `string`        | From `BaseModel`                                |
| `quizId`        | `quiz_id`        | `string`        | Parent quiz id                                  |
| `questionText`  | `question_text`  | `string`        | Prompt text                                     |
| `questionType`  | `question_type`  | `enum`          | `MULTIPLE_CHOICE`, `TRUE_FALSE`, `SHORT_ANSWER` |
| `points`        | `points`         | `integer`       | Default `1`                                     |
| `orderIndex`    | `order_index`    | `integer`       | Display order                                   |
| `codeSnippet`   | `code_snippet`   | `string`        | Optional code snippet                           |
| `imageUrl`      | `image_url`      | `string`        | Optional image                                  |
| `explanation`   | `explanation`    | `string`        | Teacher explanation                             |
| `correctAnswer` | `correct_answer` | `string`        | Canonical answer                                |
| `options`       | `options`        | `array<object>` | Embedded answer options                         |
| `createdAt`     | `created_at`     | `LocalDateTime` | Audit field                                     |
| `updatedAt`     | `updated_at`     | `LocalDateTime` | Audit field                                     |
| `deleted`       | `deleted`        | `boolean`       | Soft delete                                     |
| `deletedAt`     | `deleted_at`     | `LocalDateTime` | Soft-delete timestamp                           |
| `deletedBy`     | `deleted_by`     | `string`        | Soft-delete actor                               |

**Embedded `Option` structure**

| Field        | Stored field  | Type      | Notes              |
| ------------ | ------------- | --------- | ------------------ |
| `questionId` | `question_id` | `string`  | Parent question id |
| `optionText` | `option_text` | `string`  | Option label       |
| `isCorrect`  | `is_correct`  | `boolean` | Default `false`    |
| `orderIndex` | `order_index` | `integer` | Display order      |

**Declared indexes**

- `idx_question_quiz`: `{ quiz_id: 1, deleted: 1, order_index: 1 }`

---

### 4.11 `QuizAttempt` collection

**Collection name:** `QuizAttempt`

| Property                 | Stored field                | Type            | Notes                            |
| ------------------------ | --------------------------- | --------------- | -------------------------------- |
| `id`                     | `id`                        | `string`        | From `BaseModel`                 |
| `quizId`                 | `quiz_id`                   | `string`        | Parent quiz id                   |
| `quiz`                   | `quiz`                      | `object`        | Embedded quiz snapshot           |
| `studentId`              | `student_id`                | `string`        | Student id                       |
| `studentName`            | `student_name`              | `string`        | Display name                     |
| `score`                  | `score`                     | `BigDecimal`    | Final score                      |
| `completionTimeSeconds`  | `completion_time_seconds`   | `integer`       | Total completion time            |
| `attemptNumber`          | `attempt_number`            | `integer`       | Attempt count                    |
| `isPassed`               | `is_passed`                 | `boolean`       | Pass/fail                        |
| `startedAt`              | `started_at`                | `LocalDateTime` | Start timestamp                  |
| `submittedAt`            | `submitted_at`              | `LocalDateTime` | Submit timestamp                 |
| `savedAnswersJson`       | `saved_answers_json`        | `string`        | Autosave payload                 |
| `flaggedQuestionIdsJson` | `flagged_question_ids_json` | `string`        | Flagged question ids payload     |
| `currentQuestionIndex`   | `current_question_index`    | `integer`       | Default `0`                      |
| `answers`                | `answers`                   | `array<object>` | Embedded `AttemptAnswer` entries |
| `createdAt`              | `created_at`                | `LocalDateTime` | Audit field                      |
| `updatedAt`              | `updated_at`                | `LocalDateTime` | Audit field                      |
| `deleted`                | `deleted`                   | `boolean`       | Soft delete                      |
| `deletedAt`              | `deleted_at`                | `LocalDateTime` | Soft-delete timestamp            |
| `deletedBy`              | `deleted_by`                | `string`        | Soft-delete actor                |

**Embedded `AttemptAnswer` structure**

| Field            | Stored field      | Type      | Notes                        |
| ---------------- | ----------------- | --------- | ---------------------------- |
| `question`       | `question`        | `object`  | Embedded `Question` snapshot |
| `selectedOption` | `selected_option` | `object`  | Embedded `Option` snapshot   |
| `textAnswer`     | `text_answer`     | `string`  | Free-text answer             |
| `isCorrect`      | `is_correct`      | `boolean` | Default `false`              |

**Declared indexes**

- `idx_attempt_quiz_student`: `{ quiz.id: 1, student_id: 1, deleted: 1 }`
- `idx_attempt_student`: `{ student_id: 1, deleted: 1, started_at: -1 }`

---

## 5. Enum Reference

| Enum                   | Values                                                           |
| ---------------------- | ---------------------------------------------------------------- |
| `EAccessStatusRoadmap` | `GROUP`, `ALL`                                                   |
| `ECreationSource`      | `MANUAL`, `AI_GENERATED`, `AI_ASSISTED`                          |
| `ERoadMapPermission`   | `EDIT`, `VIEW`, `OWNER`                                          |
| `ERole`                | `STUDENT`, `TEACHER`                                             |
| `ENodeStatus`          | `PENDING`, `IN_PROGRESS`, `DONE`, `SKIP`                         |
| `ENodeType`            | `NO_TOPIC_NODE`, `TOPIC_NODE`                                    |
| `EReactionContent`     | `LIKE`, `DISLIKE`, `LOVE`, `HAHA`, `WOW`, `SAD`, `ANGRY`, `STAR` |
| `EAssignmentType`      | `FILE_UPLOAD`, `TEXT_SUBMISSION`                                 |
| `ESubmissionStatus`    | `PENDING`, `GRADED`                                              |
| `QuestionType`         | `MULTIPLE_CHOICE`, `TRUE_FALSE`, `SHORT_ANSWER`                  |

---

## 6. Design Notes

1. **Soft delete is the default strategy** across both modules.
2. **Most relationships use string ids**, not enforced foreign keys.
3. **Roadmap content is heavily embedded** (`nodes`, `edges`, `permissions`, `resources`) to optimize full-roadmap reads.
4. **Learning content mixes dedicated collections and embedded snapshots**, especially for `Quiz`, `Question`, and `QuizAttempt`.
5. **Redis-backed realtime features are separate** from the MongoDB data model and are not represented in this schema file.

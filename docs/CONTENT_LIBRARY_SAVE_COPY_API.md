# Content Library Save copy API

`GET /api/v1/content-library/assets/{type}/{assetId}` returns a read-only content preview only when the authenticated teacher owns the asset. It includes the type-specific body (Quiz questions, Assignment prompt, or Flashcard cards) without attempts, submissions, or learning results.

`POST /api/v1/content-library/assets/copy` accepts a teacher's edited working copy and creates a new library asset only when Save copy is confirmed.

The request includes `type`, `sourceAssetId`, a client generated `requestId`, `title`, and `description`. Type-specific editable payload is limited to:

- Quiz: `durationMinutes`, `maxAttempts`, `questions`, and each question's text, type, choices, answer, points, image, code, and explanation.
- Assignment: `assignmentType` and descriptive fields.
- Flashcard: `cards` with front, back, and hint text.

The contract does not accept roadmap or class placement, attachment, visibility, attempts, submissions, evidence, study progress, or results. The server verifies the teacher owns the source asset, creates an unplaced and unshared library asset, and treats a repeated request ID with the same payload as an idempotent retry. A request ID reused with different content is rejected.

Duplicate endpoints remain available for existing clients. Content Library's Copy action opens a client-side working copy; it calls this endpoint only after an explicit Save copy action.

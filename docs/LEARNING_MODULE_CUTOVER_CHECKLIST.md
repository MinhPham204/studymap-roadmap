# Learning Module Cutover Checklist

## Purpose

This checklist is used when retiring `learning-serice` after the quiz/question/attempt logic has been consolidated into `roadmap-service`.

## Pre-cutover checks

- [x] `roadmap-service` exposes the migrated learning controllers under both:
  - `/road-map/api/v1/**`
  - `/road-map/learning/api/v1/**`
- [x] `api-gateway` routes `/learning/**` to `roadmap-service`
- [x] No `RoadmapGrpcClient` dependency remains inside `com.techmap.learning.*`
- [ ] Teacher quiz CRUD flow works from the migrated module
- [ ] Student available-quiz and attempt flows work from the migrated module
- [x] IDE/build validation is clean for the touched files

> Runtime teacher/student smoke verification is still pending and should be executed through the gateway before disabling `learning-serice`.

## Disablement steps for `learning-serice`

1. Keep the old `learning-serice` deployed during the confidence window.
2. Route `/learning/**` traffic through `api-gateway` to `roadmap-service`.
3. Verify teacher and student smoke flows against the gateway.
4. Stop sending user traffic directly to `learning-serice`.
5. Disable or remove the `learning-serice` container from local/dev deployment after verification.

## Rollback notes

If the migrated module shows regressions:

1. Repoint `LEARNING_SERVICE_URI` back to the old learning service endpoint.
2. Restart `api-gateway` so `/learning/**` traffic returns to the legacy service.
3. Re-enable the `learning-serice` container if it was stopped.
4. Keep `roadmap-service` learning endpoints in place for investigation, but stop routing production traffic to them until the issue is fixed.

# Legacy completion commands

C3 requires completion based on learning evidence. The legacy APIs must not let a caller create completion by asserting it.

| Request (backend path) | Result |
| --- | --- |
| `POST /api/roadmap-tracking-progress/done/{roadmapId}` | HTTP 410, application code 1036: bulk completion retired. No progress reads or writes. |
| `PATCH /api/roadmap-tracking-progress/{roadmapId}` with `{"nodeId":"n1","status":"DONE"}` | HTTP 403, code 1037: completion requires learning evidence. No progress reads or writes. |
| PATCH with blank nodeId, missing status or invalid enum | HTTP 400, no progress persistence. |

The gateway prefix remains `/roadmap`. Missing authentication returns HTTP 401. No authenticated role can bypass the completion guard. The internal `markAllDone` and `updateTracking(...DONE)` service methods also reject before repository access. There is no caller-controlled flag to override this.

Progress reads, reset and PENDING/IN_PROGRESS/SKIP updates retain their existing behavior. Existing DONE records are not migrated, deleted or certified as trustworthy by this change.

The learner status dropdown displays stored completion but disables choosing DONE and explains that completion is calculated from learning requirements. The roadmap outline displays completion as an indicator rather than a button which can assert or toggle it. A stale frontend attempting DONE still receives backend rejection.

The evidence-backed algorithm and A/B event integration are not implemented here; this change does not define D01/D02/D11, count learning nodes, isolate allocations or complete C3. New completion cannot currently be self-asserted through the legacy APIs. Future trusted evidence processing must be separately implemented and tested.

`LegacyCompletionGuardTest` covers HTTP role/authentication behavior, repeated individual DONE calls, direct service rejection without repository calls, malformed input and continued non-completion/read/reset behavior. Run with Java 21/Maven: `mvn -B -ntp -Dtest=LegacyCompletionGuardTest test`. See root `ACCEPTANCE_C3_GUARD.md` for actual combined regression results and outstanding manual acceptance. Deploy the backend guard and aligned frontend together; retain the guard during UI rollback.

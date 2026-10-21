# Roadmap count limits

Roadmap creation (manual and AI import) reads the authenticated user's current
plan from Payment's existing `GET /api/v1/subscriptions/current` endpoint. The
original bearer token is forwarded. Payment returns FREE when the user has no
active subscription, so purchasing a plan is not required for initial creation.

The local count policy is configured in `application.yaml`:

| Plan | Default maximum | Environment override |
| --- | --- | --- |
| FREE | 5 | `ROADMAP_LIMIT_FREE` |
| PRO | 50 | `ROADMAP_LIMIT_PRO` |
| ENTERPRISE | Unlimited (`-1`) | `ROADMAP_LIMIT_ENTERPRISE` |

Only owned, non-deleted roadmaps count toward this limit. At the limit, creation
returns the existing ROADMAP_LIMIT_EXCEEDED error. Limits do not restrict node
count and do not change storage quotas. Unknown/missing plan types and Payment
request failures are rejected rather than granting unlimited access.

To rebuild and restart only Roadmap in the local dev stack:

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build --no-deps roadmap-service
```

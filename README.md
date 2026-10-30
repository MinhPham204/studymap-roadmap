# Roadmap Service

MeMap's roadmap and learning backend. Two contexts share this deployable: `com.techmap.roadmap` for roadmap graphs, sharing, progress, notes, interactions, focus/glossary; and `com.techmap.learning` for quizzes, attempts, assignments, submissions, and flashcards.

HTTP **8083**, servlet context **`/road-map`**; gRPC **9083**. Current stack: Java 21, Spring Boot **3.5.4**, Spring Data MongoDB, Redis, gRPC, OpenFeign/HTTP clients, Apache POI, and SpringDoc. This README was checked against workspace source on 2026-10-22.

## Persistence and communication

Heartbeat của flashcard đã được giao cho lớp có thể ghi nhận hoạt động khi giáo viên
chưa cấu hình yêu cầu học. Việc này không tự cấu hình kế hoạch hoặc hoàn thành hoạt
động; điều kiện tài liệu/video và kết quả phiên flashcard vẫn được xử lý riêng.

- MongoDB database **`roadmap-db`** in StudyMap's `memap-mongo`, also used by Hocuspocus. Graph nodes/edges are embedded in roadmap documents; learning and collaboration-related records use their own collections.
- The configured Spring cache manager is **Redis**, with 10-minute TTL and null caching disabled. Caffeine imports/dependencies do not make the current configuration an automatic two-layer cache.
- Hocuspocus publishes `DOCUMENT_UPDATED` snapshots to Redis stream **`roadmap-document-updates`**; Roadmap's consumer persists changes. The Hocuspocus WebSocket server itself listens on 1234 as a separate process.
- Notification events use Redis stream **`notification_stream`**. This service does not implement RabbitMQ notification publishing.
- gRPC clients reach Profile (9082) and Storage (9088); this service exposes Roadmap gRPC on 9083 for AI/Storage clients.
- HTTP integrations call Payment for subscription lookup, Profile for user lookup, and Storage for file operations. Roadmap does not connect directly to MinIO; object-store credentials belong in Storage.

## HTTP paths

### Đọc Published của dữ liệu cũ

`GET /api/roadmap/{roadmapId}/published` ưu tiên `RoadmapPublishedCurrent`, sau đó
`RoadmapPublishedVersion`, cuối cùng là snapshot lớp học `PublishedRoadmapVersion`
mới nhất theo `publishedAt` và `_id`. Đường đọc tương thích không ghi/migrate dữ liệu,
không lấy graph Draft và không tạo publish-event/checkpoint hay activity identity giả.
Nếu không có snapshot đã xuất bản trong cả ba nguồn, API vẫn trả lỗi 1039/HTTP 404.
Kiểm tra hồi quy: `./mvnw -Dtest=RoadmapVersionServiceTest test`.

Direct base: `http://localhost:8083/road-map`. Gateway base: `http://localhost:8090/roadmap`. Gateway rewrites `/roadmap/...` to `/road-map/...`; append the relative paths below once.

| API area | Actual relative paths / examples |
| --- | --- |
| Roadmap creation | POST `/api/roadmap`; POST `/api/roadmap/ai-generated` |
| Lists and reads | GET `/api/roadmap/my-roadmap`, `/api/roadmap/accessible`, `/api/roadmap/{roadmapId}` |
| Public-content reads | GET `/api/roadmap/public`, `/api/roadmap/public/{roadmapId}` |
| Graph/info updates | PATCH `/api/roadmap/node/{roadmapId}`, `/api/roadmap/node/status/{roadmapId}`, `/api/roadmap/edge/{roadmapId}`, `/api/roadmap/info/{roadmapId}` |
| Scope/image/resources | `/api/roadmap/{roadmapId}/scope`, `/api/roadmap/image/{roadmapId}`, `/api/roadmap/{roadmapId}/resources` |
| Categories | `/api/roadmap-category` |
| Sharing/permissions | `/api/roadmap/scope/user/{roadmapId}`, `/api/roadmap/{roadmapId}/teachers`, `/students`, `/permissions` |
| Spreadsheet membership import | POST `/api/roadmap/{roadmapId}/permissions/import`; import-job status endpoints |
| Notes/comments/reactions/glossary | Under `/api/roadmap/{roadmapId}/notes`, `/comments`, `/reactions`, `/glossary`, plus node/comment-specific routes |
| Progress | `/api/roadmap-tracking-progress/{roadmapId}` and node/reset/done variants |
| Focus sessions | `/api/roadmap/{roadmapId}/focus-tracking/sessions`, `/api/roadmap/focus-tracking/sessions`, `/api/roadmap/focus-tracking/statistics` |
| Teacher quiz management | `/api/v1/quizzes`, `/api/v1/quizzes/{quizId}/questions` |
| Student quiz lifecycle | `/api/v1/quizzes/{quizId}/attempts/start`, `/api/v1/quiz-attempts/{attemptId}/auto-save`, `/api/v1/quiz-attempts/{attemptId}/submit` |
| Other attempt APIs | `/api/v1/quizzes/{quizId}/attempts`, `/api/v1/attempts/{attemptId}`, statistics and result routes |
| Assignments | `/api/roadmap/{roadmapId}/assignments`, `/api/assignment/{id}`, `/api/assignment/workspace`, submit/submission/grading routes |
| Teacher flashcards | `/api/v1/flashcard-sets` |
| Student flashcards | `/api/v1/student/flashcards` |

Quiz/flashcard controllers also declare `/learning/api/v1/...` aliases inside the same servlet context. They do not create a separate gateway `/learning/**` route. For complete methods, parameters, and DTOs, use current controller source and Swagger rather than inferring endpoints from feature names.

## Access and plan behavior

- The service uses `TrustedGatewayJwtDecoder`, parsing forwarded JWT claims without independently verifying signature/issuer/expiry. External users rely on Gateway's Keycloak validation.
- Controller method roles and service-level ownership/sharing checks vary by operation. For example, manual creation requires TEACHER; AI import allows TEACHER or STUDENT. A feature's presence does not grant every authenticated user access.
- Roadmap's direct security filter permits its `/api/roadmap/public/**` reads anonymously, but the current Gateway filter still requires authentication for their `/roadmap/...` equivalents.
- Node statuses are `PENDING`, `IN_PROGRESS`, `DONE`, **`SKIP`**.
- Manual creation and AI import consult Payment's **GET `/api/v1/subscriptions/current`**, forwarding the caller's bearer token and reading `data.planType`.
- Local roadmap-count defaults are FREE **5**, PRO **50**, ENTERPRISE **unlimited (-1)**. Only owned, non-deleted roadmaps count. Payment failures, missing payloads, or unknown plans are rejected rather than treated as unlimited access.

See [plan-limits.md](docs/plan-limits.md) for the policy and [PaymentRestClient.java](src/main/java/com/techmap/roadmap/service/PaymentRestClient.java) for the actual contract. These limits govern roadmap count, not storage capacity or automatic credit charging.

## Configuration

[application.yaml](src/main/resources/application.yaml) imports `optional:file:.env[.properties]` relative to the process working directory.

| Variable | Application default / role |
| --- | --- |
| `MONGODB_URL` | `mongodb://localhost:27017/roadmap-db?directConnection=true` |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6382` |
| `PROFILE_GRPC_ADDRESS` | `static://profile-service:9082` |
| `STORAGE_GRPC_ADDRESS` | `static://storage-service:9088` |
| `STORAGE_GRPC_DEADLINE_MS` | `5000` |
| `STORAGE_REST_URL` | `http://localhost:8088/storage` |
| `STORAGE_INTERNAL_API_KEY` | Shared key matching Storage; default `changeme-local-dev-only` |
| `PROFILE_REST_URL` | `http://profile-service:8082/profile` |
| `PROFILE_INTERNAL_API_KEY` | Configured Profile client header; does not by itself replace Profile's JWT authentication |
| `PAYMENT_REST_URL` | `http://payment-service:8087/payment` |
| `ROADMAP_LIMIT_FREE`, `ROADMAP_LIMIT_PRO`, `ROADMAP_LIMIT_ENTERPRISE` | `5`, `50`, `-1` |
| `REDIS_STREAM_KEY` | `roadmap-document-updates` |
| `REDIS_CONSUMER_GROUP` | `roadmap-group` |
| `REDIS_CONSUMER_NAME` | `roadmap-consumer-${random.uuid}` |
| `NOTIFICATION_STREAM_KEY` | `notification_stream` |
| `GATEWAY_URL` | `http://localhost:8090`; advertised OpenAPI server uses `/roadmap` |
| `SPRING_BOOT_ADMIN_URL` | `http://localhost:8095` |
| `ROADMAP_SERVICE_URL` | `http://localhost:8083/road-map` |

For host-run services, override Docker-only Profile/Storage/Payment addresses to reachable hosts. StudyMap root does not publish Profile/Storage gRPC ports, so running only Roadmap on the host requires explicit access to those ports or different service deployment settings.

Roadmap does not read `KEYCLOAK_ISSUER_URI` / `KEYCLOAK_JWK_SET_URI` in its current decoder/configuration. MinIO root variables are not Roadmap settings. Match stream names with Hocuspocus and Notification publishers/consumers.

## Run and verify

From **StudyMap root**, after configuring the environment and initial shared infrastructure:

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build roadmap-service
docker compose -f docker-compose.yml -f docker-compose.dev.yml logs --tail 100 roadmap-service
```

Root Compose overrides MongoDB to `mongodb:27017/roadmap-db` and Storage HTTP to its container address. See [StudyMap setup](https://github.com/MinhPham204/StudyMap#readme) for databases/Keycloak. Payment and other integration dependencies must be reachable for the operations using them, even when not declared as startup dependencies.

From **roadmap-service**, with Java 21 and infrastructure available:

```powershell
./mvnw.cmd spring-boot:run
./mvnw.cmd -Dtest=PaymentRestClientTest test
./mvnw.cmd test
./mvnw.cmd package -DskipTests
```

On Unix use `./mvnw`. [Service Compose](docker-compose.yml) joins external network `studymap_memap-network`; it does not create shared databases/cache. It also publishes 8099, but current application configuration does not establish an HTTP listener on that port. Do not run a duplicate root-managed service on the same ports/container name.

Tests include Payment client, roadmap/glossary, quiz/attempt, assignment/submission, flashcard, and Spring context coverage. Some load infrastructure-backed contexts; the list of test files does not imply an isolated environment or a passing full suite. Dockerfile builds skip tests.

## Database and API documentation

- [roadmap-db.js](src/main/resources/db/mongo/roadmap-db.js) documents MongoDB collections, fields, relationships, and index observations. It is a readable snapshot, not a data export or automatic migration; newly added source entities can exceed that snapshot.
- [Service documentation index](docs/README.md)
- [Health](http://localhost:8083/road-map/actuator/health)
- [Swagger UI](http://localhost:8083/road-map/swagger-ui.html)
- [OpenAPI JSON](http://localhost:8083/road-map/api-docs)

Multipart defaults are 5 MB per file/request in the current YAML; this is separate from Storage's larger limit. Responses vary between roadmap/learning controllers; inspect their DTOs before assuming one global pagination/envelope format.

## StudyMap automation

[notify-studymap.yml](.github/workflows/notify-studymap.yml) sends `roadmap-service-main-updated` on `main` pushes or manual runs when `STUDYMAP_DISPATCH_TOKEN` is configured. Otherwise it warns/skips.

StudyMap's published updater tracks Roadmap `main`, records the gitlink on its default branch, and supports 15-minute scheduled checks/manual runs. [Roadmap main](https://github.com/MinhPham204/roadmap-service/tree/main) opens the branch directly.

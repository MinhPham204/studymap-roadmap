# studymap-roadmap

Core service of [StudyMap](https://github.com/MinhPham204/studymap-platform), a learning platform built around visual roadmaps. It owns the roadmaps and everything that happens on them: versions, learning activities, classes and the community forum.

**Stack:** Java 21 · Spring Boot 3.5.4 · MongoDB · Redis (cache, Streams, Pub/Sub) · RabbitMQ · gRPC · Apache POI · jsoup · Caffeine

## Modules

The service is one deployable application divided into three modules:

| Package | Responsibility |
| --- | --- |
| `com.techmap.roadmap` | Roadmap graph, drafts and published versions, categories, permissions, comments, glossary, notes, progress, study time |
| `com.techmap.learning` | Quizzes and attempts, assignments and grading, flashcards, content library, AI knowledge checks, My Learning, Community |
| `com.techmap.classes` | Classes, groups, announcements, roadmap allocations, deadlines, class dashboard, audit log |

### Features

- **Draft and publish.** Teachers edit one shared draft. Publishing creates an immutable version, and classes stay on the version they were assigned.
- **Learning activities on nodes.** Quizzes, assignments and flashcards are attached to roadmap nodes. A video can require a quiz before the student continues.
- **AI knowledge checks.** The [AI service](https://github.com/MinhPham204/studymap-ai) drafts questions or flashcards from a lesson; the teacher edits, approves and publishes them.
- **Assessment analytics.** Student scores and per-question results for one class or for self-study, limited to the students the teacher may see.
- **Class allocation.** A roadmap is assigned to a class or group with a schedule, required items and redo requests. Deadline reminders go out as notifications.
- **Community.** Topics, posts, replies, reactions, accent-insensitive search, images and clips, reports and admin moderation.
- **Spreadsheet import** of roadmap members and flashcards.

## How it works with other services

```mermaid
flowchart LR
    Collab[studymap-collab] -->|draft checkpoints| Stream[(Redis Streams)] --> Roadmap[studymap-roadmap]
    Roadmap -->|save confirmed| Collab
    Roadmap -->|notification_stream| Notification[studymap-notification]
    Roadmap -->|generate questions| AI[studymap-ai]
    Roadmap -.->|embedding sync, optional| Rabbit[[RabbitMQ]] -.-> AI
    Roadmap -->|gRPC| Profile[studymap-profile]
    Roadmap <-->|gRPC| Storage[studymap-storage]
    Roadmap -->|plan limits| Payment[studymap-payment]
    Roadmap --> Mongo[(MongoDB)]
```

1. [studymap-collab](https://github.com/MinhPham204/studymap-collab) sends draft checkpoints to the `roadmap-document-updates` stream. This service writes the draft to MongoDB, then confirms the save. Unprocessed checkpoints are picked up again.
2. When embedding sync is enabled (`app.embedding-sync.dispatcher-enabled`, off by default), lesson changes go through an outbox to RabbitMQ so the AI service can update its vectors.
3. The storage service asks this service over gRPC whether a user may open a file used in a roadmap, quiz attempt or community post.
4. Creating a roadmap checks the limit of the owner's plan in the payment service.

## API

Base URL: `http://localhost:8083/road-map`, or `http://localhost:8090/roadmap` through the [gateway](https://github.com/MinhPham204/studymap-gateway).

| Area | Base paths |
| --- | --- |
| Roadmaps, permissions, comments, glossary, notes | `/api/roadmap` |
| Draft and versions | `/api/roadmap/{roadmapId}/draft`, `/publish`, `/published`, `/versions` |
| Categories | `/api/roadmap-category` |
| Progress and study time | `/api/roadmap-tracking-progress`, `/api/roadmap/{roadmapId}/focus-tracking`, `/api/roadmaps/{roadmapId}/nodes/{nodeId}/resources/{resourceId}/study` |
| Quizzes and attempts | `/api/v1/quizzes`, `/api/v1/quiz-attempts` |
| Assignments | `/api/roadmap/{roadmapId}/assignments`, `/api/assignment` |
| Flashcards | `/api/v1/flashcard-sets`, `/api/v1/student/flashcards` |
| AI knowledge checks | `/api/v1/knowledge-check` |
| Content library, My Learning | `/api/v1/content-library`, `/api/v1/my-learning` |
| Community | `/api/v1/community`, `/api/admin/community` |
| Classes | `/api/classes`, with `/groups`, `/announcements`, `/allocations`, `/audit` |

gRPC on port 9083: `RoadmapLookupService`, defined in [roadmap_lookup.proto](src/main/proto/roadmap/roadmap_lookup.proto).

Full models are in Swagger UI: http://localhost:8083/road-map/swagger-ui.html

## Configuration

Copy `.env.example` to `.env`. The main variables are:

| Variable | Default / purpose |
| --- | --- |
| `MONGODB_URL` | `mongodb://localhost:27017/roadmap-db?directConnection=true` |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6382` |
| `PROFILE_GRPC_ADDRESS`, `STORAGE_GRPC_ADDRESS` | gRPC addresses of the profile and storage services |
| `PROFILE_REST_URL`, `STORAGE_REST_URL`, `PAYMENT_REST_URL` | HTTP addresses of the same services and payment |
| `APP_KNOWLEDGE_CHECK_AI_BASE_URL`, `APP_KNOWLEDGE_CHECK_INTERNAL_API_KEY` | AI service used to draft questions |
| `STORAGE_INTERNAL_API_KEY`, `INTERNAL_API_KEY` | Shared keys for service-to-service calls |
| `ROADMAP_PUBLISH_CHECKPOINT_TIMEOUT_MS` | `15000`; how long Publish waits for the latest edits |

All other settings are in [application.yaml](src/main/resources/application.yaml).

## Run

With the whole stack, follow the [platform setup guide](https://github.com/MinhPham204/studymap-platform#getting-started). To run only this service you need Java 21, MongoDB as a replica set, Redis and RabbitMQ, plus the other services for the features that call them:

```bash
./mvnw spring-boot:run   # ./mvnw.cmd on Windows
./mvnw test
```

Some tests load a full Spring context and need that infrastructure.

Health: http://localhost:8083/road-map/actuator/health

## Project structure

```text
src/main/java/com/techmap/
├── roadmap/     # Roadmaps, versions, embedding outbox, gRPC, security
├── learning/    # Assessment, flashcards, community, my learning, knowledge checks
├── classes/     # Classes, allocations, announcements, dashboard
└── shared/      # Common response types
src/main/proto/  # gRPC contracts
docs/            # Allocation contract, class management, content library, plan limits
```

More detail: [service documentation](docs/README.md), [MongoDB collections](src/main/resources/db/mongo/roadmap-db.js).

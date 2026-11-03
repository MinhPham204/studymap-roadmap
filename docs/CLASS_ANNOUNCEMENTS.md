# Class/group announcements — C2 partial tasks 4.1–4.2

These endpoints use the existing `/roadmap` gateway prefix and standard ApiResponse envelope. All identity comes from JWT, and every operation checks the parent class.

| Method | Backend path | Behavior |
| --- | --- | --- |
| GET | `/api/classes/{classId}/announcements` | Owner sees all; students see announcements addressed to their enrollment and still authorized by the current class/group roster. Newest first. |
| POST | `/api/classes/{classId}/announcements` | Owner with TEACHER role posts an announcement; returns saved announcement, HTTP 201. |
| POST | `/api/classes/{classId}/announcements/{announcementId}/retry` | Owner retries pending notification delivery; returns current saved state. |

Create body: `{"requestId":"<UUID>","title":"Reminder","body":"Read the class introduction.","groupId":null}`. `groupId: null` targets the whole class; otherwise it must identify a group in that class. Title/body are required, trimmed, and limited to 200/5000 characters. Request identity is generated once by the frontend compose form; identical retries return the original announcement instead of creating duplicates. Reusing that identity with different content is rejected (400); cancel/reopen the form to create a different announcement.

Response: `{announcementId,classId,groupId,title,body,createdAt,pendingNotifications}`. Only owners receive `pendingNotifications`; student responses contain neither delivery state nor recipient lists. Authentication failures return 401; role/ownership/access failures return 403; a foreign/missing group or mismatched announcement/class returns 404. Validation failure does not save or send anything.

## Audience and privacy

Recipient enrollment identities are captured at posting. Later additions to a class/group do not receive historical announcements. Leaving/rejoining a class does not restore access to messages sent to an old enrollment. Removing a student from a group revokes reads; deleting the group hides its messages from students. Owners retain the record. Every read and delivery retry intersects the original recipients with current class/group membership.

The existing Redis Stream publisher sends `CLASS_ANNOUNCEMENT` events with `reference_type=CLASS`, `reference_id=classId`, and metadata containing only a stable `eventId` for announcement/recipient. Private title/body and recipient lists are not put in notifications. The consumer uses built-in generic text and deduplicates retries across different Redis record IDs using that stable event identity. Other event types keep their existing behavior.

The notification bell opens `/classes/{encodedClassId}#announcements`; reading the message requires the class API authorization. Old generic notifications do not reveal private announcement content after removal.

## Failure behavior

MongoDB saves the announcement and original recipients before publishing. Each successful publication records its recipient; a transport exception leaves that recipient pending and does not lose the announcement. The owner sees pending delivery and can retry through the UI or retry endpoint. Successfully recorded recipients are not resent. If publication succeeds but its database update is interrupted, retry uses the same event identity so the consumer can deduplicate. This delivery has explicit/manual retry, not an automatic background dispatcher. Pending counts include only recipients who remain eligible.

## Verification and deployment

`ClassAnnouncementApiIntegrationTest` exercises Spring MVC, JWT roles and a real isolated MongoDB; the publisher is mocked for exact recipients/failure tests. `ClassAnnouncementConsumerTest` exercises the consumer with mocked Redis/repositories. `ClassAnnouncementLiveTransportTest` additionally verifies real Redis Stream, consumer, MongoDB persistence, Pub/Sub and HTTP SSE, recipient/inbox isolation and duplicate delivery suppression. It starts at the Redis event contract and uses a test-only identity decoder with the production security chain, not Keycloak or the roadmap-service publisher. Browser/gateway/class-API acceptance remains unexecuted.

`ClassAnnouncements.test.tsx` exercises composer, targeting, student UI and retries. `Notification.test.tsx` verifies bell navigation from stored/live events, recipient filtering, deduplication, preserving live events while the initial inbox loads, and ignoring stale responses after an identity change. Inbox loading now merges by notification ID and cancels stale responses instead of replacing newer live state.

Deploy/rebuild notification-service with the new event type and generic renderer before enabling the roadmap-service announcement publisher and frontend. An old consumer rejects unknown event types. Follow root `ACCEPTANCE_C2.md` for commands, actual results and remaining manual acceptance. Version/deadline-change notifications and allocation links are not implemented; tasks 4.1/4.2 remain open for those parts.

# Roadmap được giao trong Shared with me

Phạm vi sửa lỗi C2 (class allocation/navigation), owner C; reviewer chính B, A cùng review hợp đồng danh sách và reader. Không đánh dấu các task nghiệm thu C2 hoàn tất từ bản sửa này.

`GET /roadmap/api/roadmap/accessible?page=1&size=6&search=...` giữ các roadmap được chia sẻ trực tiếp và bổ sung các lần giao của những lớp mà người dùng hiện là học sinh. Danh tính lấy từ JWT, không nhận studentId từ client.

- Chia sẻ trực tiếp: nguồn `DIRECT` không có ngữ cảnh lớp; mở `/roadmap/{roadmapId}` theo quyền roadmap hiện hữu.
- Giao qua lớp: ngữ cảnh `classId`, `className`, `allocationId` nằm trong nguồn của mục; metadata tên/mô tả/category lấy từ Published hiện hành, không lấy Draft. Không trả graph hoặc hoạt động lớp qua API danh sách.
- Thẻ được giao mở `/roadmap/{roadmapId}?classId=...&allocationId=...`, rồi reader dùng `GET /roadmap/api/classes/{classId}/allocations/{allocationId}/published`. Tracking/activity tiếp tục giữ allocationId theo hợp đồng hiện có.
- Từ change `group-shared-roadmaps-by-roadmap` (02/12/2026), mỗi roadmap là **một mục**, kèm `sources`: mỗi lần giao lớp là một nguồn `CLASS` (`classId`, `className`, `groupId`, `groupName`, `allocationId`, `publishedAvailable`, `progress`, `startAt`, `deadlineAt`), chia sẻ trực tiếp là một nguồn `DIRECT` (`publishedAvailable`, `progress`). Không gộp hai lần giao, không cộng tiến độ. Chia sẻ trực tiếp không tự chuyển thành một allocation bất kỳ. `startAt`/`deadlineAt` là lịch của cả lần giao, không gồm hạn node hoặc hoạt động.
- Mục có từ hai nguồn trở lên để `classId`, `className`, `allocationId`, `progress` cấp mục là `null`; mục một nguồn giữ các trường đó. Mục có lần giao lấy tên/mô tả/category/preview/`updatedAt` từ Published (hoặc nhãn trung tính), `nodes` và `edges` là `null`; `permission` và số sao lấy từ chia sẻ trực tiếp nếu có.
- Phân trang, `totalElements`, search, `categoryId`, `sort` tính trên mục roadmap. Mặc định theo roadmap id; `updated` theo thời điểm Published mới nhất của các lần giao. Search lọc phần chung của mục và coi ký tự regex là văn bản; tên Draft của roadmap được giao không dùng để tìm. Nguồn trong một mục: lần giao theo tên lớp rồi allocation id, chia sẻ trực tiếp cuối.
- Rời lớp/thu hồi thành viên làm allocation biến mất khỏi danh sách. API mở vẫn kiểm tra class membership và cặp class/allocation; việc xuất hiện trong danh sách không cấp quyền toàn cục vào roadmap.
- Bỏ qua roadmap đã xóa hoặc không tồn tại. Nếu có allocation và roadmap nhưng thiếu Published hợp lệ, vẫn trả dòng với `publishedAvailable: false`, tên trung tính `Assigned roadmap`, không lấy tên/nội dung Draft. Thẻ luôn mở route allocation; cờ khả dụng trong danh sách không được dùng làm quyết định cấp/thu hồi quyền. API mở kiểm tra quyền và báo lỗi nội dung theo hợp đồng. Allocation hợp lệ trả `publishedAvailable: true`.
- Thứ tự đọc tương thích: `RoadmapPublishedCurrent`, rồi `RoadmapPublishedVersion` mới nhất, sau cùng snapshot lớp cũ trong `PublishedRoadmapVersion`. Fallback cuối chỉ nhận document có `_class: com.techmap.classes.PublishedVersion`, có `publishedAt`, khớp roadmapId và chỉ có một snapshot không mơ hồ. Nếu có nhiều snapshot kiểu cũ mà không xác định được nguồn, không tự chọn. Không tạo publish/checkpoint/version identity giả, không chuyển Draft thành Published và không ghi lại dữ liệu cũ.

Xác minh tập trung: `ClassRoadmapAllocationServiceTest`, `RoadmapServiceTest`, `RoadmapItem.test.tsx`. Kiểm thử với tài khoản local phải đi qua client `memap-frontend` và luồng authorization code/PKCE; token `admin-cli` không thay thế token ứng dụng khi thiếu role mapping.

Kết quả bản đầu ngày 08/11/2026 (phần khóa thẻ đã được sửa tiếp theo yêu cầu người dùng):

- PASS: 18 unit test của `ClassRoadmapAllocationServiceTest`, `RoadmapServiceTest`, `RoadmapPublishedSummaryTest`; đóng gói jar trong Docker Java 21. Dùng test source riêng để chạy đúng phạm vi; không chứng nhận toàn bộ suite.
- PASS: `npm test -- --run src/features/roadmap/components/roadmap-item/RoadmapItem.test.tsx` (4 test), `npm run build`, `npm run type-check:node`, `git diff --check` ở cả hai repo.
- FAIL baseline: lệnh Maven thông thường biên dịch toàn bộ test bị chặn bởi constructor `FlashcardService` lỗi thời trong `PublishedAiLearningTest`. Không sửa hoặc đánh dấu test này đạt.
- FAIL baseline: type-check app có lỗi sẵn. So sánh với source HEAD bằng cùng TypeScript compiler host không thấy diagnostic mới do bản sửa.
- PASS trên API/Chrome local thật: đăng nhập `student.dev` qua authorization code/PKCE; trước sửa 1 allocation nhưng 0 shared rows, sau sửa 1 allocation và 1 shared row, khớp classId/allocationId/roadmapId. UI lớp `Lop 1` hiển thị `Published unavailable` và không mở nội dung ngoài ngữ cảnh.
- NOT RUN: E2E mở Published/học/nộp bài của roadmap local này, vì dữ liệu chỉ có collection `PublishedRoadmapVersion` không được reader hiện tại hỗ trợ. Không seed/migrate/Publish thay giáo viên. Cần giáo viên Publish hợp lệ hoặc một migration được giao riêng.
- Môi trường frontend sau pull thiếu `pdfjs-dist` trong lockfile nên `npm ci` thất bại. Đã cài dependency local bằng npm 10.9.2 với `--no-save --package-lock=false`; giữ nguyên package.json và lockfile. Checkout mới vẫn cần giải quyết lệch lockfile trong task dependency riêng.

Bàn giao reviewer B/A: kiểm tra hợp đồng các trường allocation mới, phân trang kết hợp và fallback Published; không coi báo cáo này là review đã được duyệt hoặc nghiệm thu toàn bộ C2.

Sửa tiếp trong `implement-c2-class-allocation`, phần mở allocation của task 2.3:

- Bỏ khóa click sai do `publishedAvailable`; giữ classId/allocationId trên URL và kiểm tra membership ở API. Đọc snapshot Published lớp cũ theo quy tắc trên, giữ nguyên allocation và tiến độ; không yêu cầu giáo viên giao hoặc Publish lại để đọc snapshot duy nhất đã có.
- Category 403 là do modal AI đóng vẫn tải dữ liệu dành cho giáo viên. Modal chỉ tải category khi mở; không nới quyền API cho student.
- Reminder 500 là do jar Payment local cũ thiếu endpoint đang có trong source. Đã build source hiện tại và cập nhật jar trong chính container Payment, không sửa source Payment hoặc tạo container.
- PASS thực tế: `student.dev` mở roadmap Java từ Shared with me; API Published HTTP 200 trả 8 node, Chrome giữ đúng classId/allocationId và hiển thị nội dung. Reminder HTTP 200; Chrome không gửi request category khi student vào dashboard.
- PASS bản cuối: 5 test frontend của RoadmapItem/AIGenerateRoadmapModal và frontend build; 21 test Roadmap gồm service/summary/membership và controller trả lỗi 403; 2 test SubscriptionReminderService. Các suite Java này chạy theo phạm vi, không chứng nhận toàn bộ test của repo.
- PASS kiểm tra lại qua gateway sau khi cập nhật jar cuối: `student.dev` mở Published HTTP 200/8 node, thay allocation ID trả HTTP 403 (không còn 500), reminder HTTP 200; Chrome click Shared with me tải đúng allocation và không có lỗi category/reminder nêu trong yêu cầu.
- Test/build Java chạy trong `/tmp` của container Roadmap hiện có, dùng JDK của nó; protobuf tái dùng source sinh từ proto không thay đổi. Cập nhật jar bằng stop/copy/start, giữ nguyên ID của cả Roadmap và Payment. Các lần recreate container từ image cũ sẽ cần build source hiện tại; không coi jar local đã được cập nhật là image đã được phát hành.
- C2 vẫn 5/13 task hoàn tất: task 2.3 còn yêu cầu rộng hơn về group targeting/source selection; không đánh dấu hoàn tất toàn bộ từ sửa lỗi điều hướng này. Không archive, commit, push, migration hoặc thay bằng chứng học lịch sử.

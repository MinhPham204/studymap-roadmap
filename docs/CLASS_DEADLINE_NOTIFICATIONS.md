# Roadmap được giao và thông báo deadline

Phạm vi C: class/allocation/dashboard/alert. Reviewer chính B; A review tích hợp Published.

## Dashboard học sinh

`GET /api/roadmap/accessible` kết hợp quyền chia sẻ trực tiếp với các lần giao roadmap trong lớp/nhóm hiện tại. Mỗi allocation giữ `classId`, `className`, `allocationId`; cùng roadmap ở hai lớp là hai ngữ cảnh khác nhau. Danh sách dùng nội dung Published, không đưa tên/nội dung Draft vào thẻ được giao. Lọc, sắp xếp và phân trang áp dụng lên danh sách đã kết hợp.

Thẻ mở `/roadmap/{id}?classId=...&allocationId=...`. Quyền truy cập Published vẫn được kiểm tra tại API lớp; thẻ không cấp quyền sửa hoặc bỏ qua thời gian bắt đầu.

## Deadline

Sau khi lưu thay đổi deadline thành công, sự kiện durable được dispatcher gửi cho học sinh hiện còn trong lớp/nhóm. Nội dung gồm thời hạn theo UTC+7 và liên kết allocation. Đổi thời gian bắt đầu đơn thuần dùng thông báo lịch thông thường; xóa hết deadline dùng thông báo gỡ hạn. Sự kiện lịch đã bị thay thế không được gửi.

Theo D12, job chạy **08:00 Asia/Bangkok (UTC+7)**, tạo nhắc hạn trong 24 giờ tới và thông báo quá hạn. Deadline có thể ở cấp allocation, node hoặc activity còn tồn tại trong Published/ngữ cảnh lớp. Đây là lịch nhắc hằng ngày, không phải timer gửi đúng giây deadline.

Outbox có khóa xác định theo allocation/học sinh/lần tham gia/mục tiêu/thời hạn/loại nhắc. Trước khi gửi, service kiểm tra lại thành viên và deadline; bản nhắc cũ được bỏ qua. Gửi lỗi giữ trạng thái PENDING để thử lại. Notification service chặn trùng bằng insert document ID xác định. Không sao chép nội dung bài hoặc đáp án từ metadata vào hộp thư.

Thông báo hiện dựa trên lịch được giao; chưa dùng điểm hoặc tracking thủ công để suy đoán hoàn thành và ngừng nhắc. Cần tích hợp hợp đồng completion đã chốt khi có nguồn kết quả thống nhất.

## Xác minh

- Unit roadmap: `ClassSharedRoadmapsTest`, `ClassDeadlineReminderSchedulerTest`, `ClassAllocationNotificationDispatcherTest`, `ClassAllocationScheduleTest`, `RoadmapServiceCatalogQueryTest`, `RoadmapServiceTest`.
- Unit notification: `LearningAlertConsumerTest`, `ClassAnnouncementConsumerTest`, `ClassLearningNotificationContentTest`.
- Frontend: `Dashboard.test.tsx`, `RoadmapItem.test.tsx`, `Notification.test.tsx`.
- Test dùng mock, không ghi deadline giả hoặc seed vào DB đang dùng. PASS unit không chứng minh toàn bộ luồng SSE hoặc job 08:00 trên môi trường thật.

### Kết quả ngày 18/11/2026

- PASS: 49 test roadmap (47 test ban đầu, thêm 2 test phân trang), 7 test notification, 42 test frontend. Sau sửa kiểu trả về của hook test, chạy lại riêng 17 test RoadmapItem: PASS.
- PASS: build image và khởi động lại hai container roadmap/notification local, giữ nguyên môi trường/cổng; hai container healthy. Frontend dev trả HTTP 200.
- PASS: API đọc của `student.dev` trước sửa có 3 allocation nhưng 0 thẻ chia sẻ; sau sửa có đủ 3 thẻ đúng membership. Allocation Python mở Published thành công; 2 allocation Java vẫn hiển thị và báo chưa có Published. Không tự publish hoặc sửa deadline để kiểm thử.
- PASS: `npm.cmd run type-check:node`; `git diff --check` ở ba repo.
- FAIL baseline: `npm.cmd run type-check:app` còn 49 lỗi ở các phần ngoài task. Không còn lỗi ở Dashboard, RoadmapItem hoặc DTO được sửa. Build frontend toàn ứng dụng: NOT RUN.
- NOT RUN: browser/SSE E2E và chờ job 08:00 thực tế. Chưa có review B/A; không commit/push/archive.

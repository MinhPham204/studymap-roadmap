# Flashcard của roadmap được giao

Sửa lỗi trong `implement-c2-class-allocation`, phần nội dung Flashcard của task 2.1/2.3. Owner tích hợp C, B review luồng Flashcard và A review hợp đồng Published. Không đóng toàn bộ các task này hoặc nghiệm thu C2 chỉ từ bản sửa.

## Hành vi

`GET /roadmap/api/v1/student/flashcards/sets` bổ sung các bộ Flashcard thuộc Published của roadmap mà học sinh hiện được giao qua lớp, bên cạnh các bộ có quyền trực tiếp. Mỗi dòng được giao có `classId`, `className`, `allocationId`, `roadmapId`, `roadmapName` và tiến độ riêng.

- Đọc attachments Published và placement hiệu lực của allocation; override của lớp thay thế đúng logical activity, không trả thêm bộ nguồn bị thay thế.
- Snapshot lớp cũ chứa Flashcard nhúng được đọc qua `LegacyClassPublishedSnapshot.flashcards`; giữ nội dung đã xuất bản, không lấy thẻ từ nguồn mutable để thay thế. Khi đã có Published hiện hành/Published version chuẩn, không phục hồi các bộ cũ bị gỡ bằng fallback.
- Cùng một bộ giao cho hai lớp được hiển thị thành hai dòng có tên lớp. StudentFlashcardsPage giữ tab hiện có, lọc roadmap như trước; React key và request bắt đầu học có allocation identity.
- Học sinh không được nhận toàn bộ thư viện của giáo viên chỉ vì đã tham gia một lớp.

## Phiên học

`POST /roadmap/api/v1/student/flashcards/sets/{setId}/sessions?allocationId=...` kiểm tra JWT, membership hiện tại và set thuộc Published/placement hiệu lực của allocation. Tham số allocationId là tùy chọn để giữ API non-class hiện hữu.

Phiên mới có các trường thêm `allocation_id`, `class_id`, `roadmap_id`, `roadmap_name`, `set_snapshot`. Lookup tiếp tục học và thống kê trên tab dùng student/set/allocation; lookup non-class chỉ lấy phiên có allocation_id null. Không đổi hoặc tự gán lại các bản ghi lịch sử có cấu trúc scope cũ.

Session có allocation dùng bản sao thẻ đã lưu. Get/rate/complete đều kiểm tra lại quyền thành viên; thay source sau khi bắt đầu không sửa nội dung phiên cũ. Không đặt thêm ngưỡng hoàn thành, deadline hay quy tắc kế thừa kết quả trong sửa lỗi này.

## Kiểm chứng 08/11/2026

- PASS bản cuối: 38 test chọn lọc gồm `FlashcardServiceTest`, `AllocatedFlashcardServiceTest`, `AllocatedFlashcardPersistenceTest`, `RoadmapPublishedSummaryTest`, `RoadmapServiceTest`, `ClassRoadmapAllocationServiceTest`, `ClassRoadmapAllocationControllerTest`; không skipped, package jar thành công. Có ca hai allocation cùng set, tiến độ riêng, override, set chưa giao, snapshot bất biến và thu hồi quyền get/rate/complete.
- PASS: `AllocatedFlashcardPersistenceTest` chạy trên Mongo hiện có với database mới `codex_flashcard_<UUID>`, kiểm tra prefix/UUID và database rỗng trước khi ghi, tự drop đúng database đó sau test. Xác minh query global/allocation không lẫn nhau, khi có nhiều phiên global vẫn lấy đúng phiên mới nhất, và card ID/nội dung snapshot đọc lại đúng. Không tạo container hoặc ghi database ứng dụng.
- PASS: `npm test -- --run src/pages/flashcard/StudentFlashcardsPage.test.tsx src/pages/flashcard/TeacherFlashcardsPage.test.tsx` (3 test), `npm run build`, `git diff --check`.
- TypeScript toàn app vẫn có 84 diagnostics baseline; 4 file Flashcard frontend được sửa/thêm trong lượt này không có diagnostic. Không báo type-check toàn app là PASS.
- PASS API và Chrome local thật: đăng nhập `student.dev`, tab `/flashcards/student` hiện bộ `Java cơ bản — 12 thẻ ghi nhớ.`, 12 cards, lớp `Lop 1`; allocation khớp với Shared with me. Chỉ đọc danh sách, không tạo phiên học hoặc ghi tiến độ thử của người dùng.
- NOT RUN: bắt đầu/đánh giá/hoàn tất phiên E2E trên tài khoản thật; hành vi ghi được kiểm tra bằng unit và database thử UUID. Không chứng nhận toàn bộ test suite; lỗi baseline Flashcard constructor/type-check đã ghi ở báo cáo trước vẫn là giới hạn của toàn repo.

Maven/JDK chạy trong `/tmp` của container Roadmap hiện có. Cập nhật jar bằng stop/copy/start, giữ nguyên container ID; khi dựng lại container từ image cũ cần build source hiện tại. Không commit, push, archive hoặc migrate dữ liệu thật.

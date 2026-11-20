# C2 — hợp đồng giao học current Published

Owner C; reviewer B, A/B review phần Published và evidence. Phạm vi task 2.1 của `implement-c2-class-allocation`.

## Nguồn đã duyệt

Chủ dự án xác nhận ngày 09/11/2026: Publish/Đăng là xác nhận duyệt nội dung tạo thủ công. Asset thuộc Published hiện hành hoặc đã Đăng (`visible`) được dùng để giao học; `libraryListed` và quyền sở hữu không tự xác nhận duyệt. Asset bị xóa không hợp lệ. AI knowledge check giữ luồng approve/publish hiện hữu.

API chọn asset lớp từ chối nguồn chưa Đăng. API tạo bản nháp ngay trong màn soạn hoạt động lớp vẫn giữ bản nháp cho giáo viên sửa; danh sách học sinh chỉ trả placement có nội dung đã Đăng/Published. Không coi tạo placement nháp là giao học thành công.

## Allocation và đối tượng

`POST /api/classes/{classId}/allocations` nhận `roadmapId`, `groupId` tùy chọn và `requirements` tùy chọn. Bỏ `groupId` giao toàn lớp; có `groupId` chỉ giao nhóm hiện thuộc lớp đó. Allocation mới không ghim version; mọi lần mở đọc current Published của `roadmapId`.

Danh sách allocation của giáo viên trả toàn bộ allocation thuộc lớp sở hữu. Học sinh chỉ thấy allocation thuộc đối tượng hiện tại. Mở Published, nội dung học, file Published và thông báo thay đổi áp dụng quyền nhóm; group lưu enrollment identity nên rời/vào lại lớp không phục hồi nhóm cũ. Xóa nhóm làm allocation nhóm mất đối tượng học sinh, không tự chuyển thành giao toàn lớp. Evidence và identity legacy được giữ nguyên.

## Yêu cầu hoàn thành cho A/B/C3

Mỗi phần tử `requirements` có `logicalActivityId`, `assetType` (`QUIZ`, `FLASHCARD`, `ASSIGNMENT`), `assetId`, `required`. Khi tạo allocation, các định danh phải khớp attachment Published hiện hành. `PUT /api/classes/{classId}/allocations/{allocationId}/requirements` thay toàn bộ danh sách; cho phép activity của placement đang active trong chính allocation đó. Danh sách rỗng xóa cấu hình tường minh; không tự tạo công thức C3 hay ngưỡng quiz.

Từ chối logical ID trùng, asset/type không khớp, nguồn Draft, asset chưa Đăng hoặc đã xóa, allocation/lớp/nhóm không thuộc quyền. Chỉ lưu cấu hình yêu cầu; không ghi lại điểm, bài nộp hay evidence cũ khi sửa.

## Lịch giao học và cách dùng UI

`PUT /api/classes/{classId}/allocations/{allocationId}/schedule` thay toàn bộ `startAt`, `deadlineAt`, `nodeDeadlines` bằng UTC Instant. `null` bỏ ngày bắt đầu/hạn allocation; map rỗng bỏ mọi hạn node; bỏ key trong map để node đó dùng hạn allocation, hoặc không hạn nếu allocation không có hạn. Backend từ chối hạn trước ngày bắt đầu, node không thuộc Published và thay ID lớp/allocation. Không sửa lịch của nguồn quiz/assignment hoặc allocation khác.

API mở Published và các API dùng `requireLearnerAllocation` chặn học sinh trước `startAt`; chủ lớp vẫn soạn được. `effectiveSchedule` cung cấp fallback cho tích hợp học; chưa coi task 3.2 (submission/start/result) hoàn tất chỉ từ việc có API lịch. Lịch mới chưa được áp dụng đầy đủ vào cửa sổ nộp bài cũ.

Giáo viên mở trang lớp → Roadmaps, chọn Published roadmap và `Whole class` hoặc nhóm rồi `Assign roadmap`. Mở `Details` để đặt/sửa/bỏ ngày bắt đầu, hạn allocation và hạn từng topic, bấm `Save schedule`. UI dùng múi giờ trình duyệt được ghi rõ; bỏ trống để gỡ hạn. Lỗi API giữ dữ liệu đang nhập và không báo đã lưu. Học sinh chỉ thấy allocation thuộc đối tượng và không có control sửa/giao học. `Open roadmap` giữ cả `classId` và `allocationId`.

## Phụ thuộc cần đối chiếu trước khi tiếp tục

Ngày 09/11/2026, kiểm tra mã develop thấy `FlashcardStudentController.start` chỉ nhận `setId`; `FlashcardStudySession` không có `allocationId` hay snapshot nội dung, `FlashcardService.startSession` tìm phiên theo set/học sinh. Vì vậy cùng bộ thẻ ở hai lớp vẫn dùng trạng thái phiên chung. Không diễn giải việc lọc danh sách theo nhóm là bằng chứng kết quả đã độc lập theo allocation.

Dependency gate của design yêu cầu B2 cung cấp learning evidence có scope. Task 3.2 hiện chỉ nêu Quiz/Assignment, chưa có task chuyển API/session/result Flashcard. Đề xuất cần chủ dự án xác nhận: bổ sung task tích hợp B2 Flashcard trong C2 (API/UI start/resume/rate/complete theo allocation, snapshot thẻ bất biến, kiểm tra lại quyền và lịch ở mọi thao tác). Giữ phiên cũ ở self-study/legacy, không gán lại vào lớp hay tự kế thừa kết quả. Chưa triển khai phần mở rộng này.

## Lệnh kiểm chứng

Unit test mock: `ClassRoadmapAllocationServiceTest`, `ClassAllocationAudienceTest`, `ClassActivityPublicationTest`, `ClassActivityPlacementServiceTest`. Đây không phải bằng chứng E2E hoặc persistence với MongoDB. Kết quả chạy thực tế ghi tại `ACCEPTANCE.md` ở repo tổng.

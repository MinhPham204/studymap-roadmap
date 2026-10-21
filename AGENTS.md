# Roadmap service — rules cho A/B/C

- Nếu checkout đầy đủ repo tổng, đọc `../AGENTS.md` và hướng dẫn owner trong `../docs/codex/`. Nếu chỉ clone service, báo thiếu ngữ cảnh chung và dùng nguồn tài liệu/change do người dùng cung cấp; không tự dựng yêu cầu.
- Giữ cấu trúc Java/Spring hiện tại. `com.techmap.roadmap` và `com.techmap.learning` cùng thuộc service; không tách learning thành service mới.
- Giữ API response/error/security theo các controller/service lân cận. Chỉ thêm lớp trừu tượng hoặc thay mapper khi task có nhu cầu cụ thể.

## Phạm vi người phụ trách

| Owner | Phần chính | Cần review cùng |
| --- | --- | --- |
| A | Roadmap, Draft/Version, graph/content/resource, export/compare, migration | B cho assessment snapshot; C cho quyền/allocation |
| B | Quiz/question/attempt/assignment/flashcard, note/bookmark/highlight, Community, chỉ số điểm | A cho nguồn/version; C cho kết quả/quyền lớp |
| C | Class/member/group/allocation, deadline, completion/activity/dashboard/alert | A/B là người cung cấp dữ kiện |

- Các module tương lai trong bảng là phạm vi kế hoạch, không phải xác nhận đã có entity/API.
- Owner theo tính năng, không phải quyền độc chiếm toàn bộ file/service. Thay đổi DTO/entity/config dùng chung phải nêu người tiêu thụ và cách tích hợp.

## Bất biến cần bảo vệ khi triển khai task liên quan

- Published và đề bài lịch sử không đổi vì Draft hoặc assessment mới được sửa. Restore tạo nội dung sửa mới và giữ lịch sử.
- Kết quả/resource state/video/progress phải phân biệt học sinh, lần giao và phiên bản. Legacy/self-study thiếu ngữ cảnh giữ riêng; không suy đoán lịch sử.
- Kiểm tra quyền theo quan hệ roadmap/class ở backend, gồm start/submit/result/export và truy cập ID trực tiếp. Role TEACHER không cấp toàn quyền.
- Note/highlight/bookmark thuộc người tạo; chủ roadmap/giáo viên không tự đọc được ghi chú riêng.
- Bài optional không chặn completion; pending grading không là điểm 0 hoặc đã đạt; chỉ tính node học tập, xử lý mẫu số 0.
- Ngưỡng đạt, bắt buộc từng câu/cả bài, tổng hợp nhiều lượt làm, deadline và chuyển bản phải theo quyết định đã xác nhận.
- Mốc 2/3 video kiểm tra phía server ở mọi đường mở/làm quiz liên quan. Đủ xem không tự đồng nghĩa hoàn thành node.
- Không xóa file còn tham chiếu từ phiên bản/bài nộp; phối hợp `storage-service`.
- Không tháo writer/consumer realtime trong task không có phạm vi cutover. Giữ dữ liệu, cache/version và các chức năng Redis khác.

## Kiểm tra

- Trong thư mục service, dùng `./mvnw.cmd test` trên PowerShell hoặc `./mvnw test` trên Unix.
- Khi phát triển, chọn test lớp liên quan bằng `./mvnw.cmd -Dtest=TenLopTest test`; trước bàn giao mở rộng theo phạm vi task.
- Integration/context test có thể cần DB, Keycloak, Redis hoặc dịch vụ khác; xác nhận cấu hình thử trước khi chạy. Không coi toàn suite đã pass nếu chỉ chạy unit được chọn.

package com.techmap.roadmap.dto.response.excelimport;

import lombok.*;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProfileApiResponse {
    private int code;
    private String message;
    private PageResult result;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PageResult {
        private int currentPage;
        private int totalPages;
        private int pageSize;
        private long totalElements;
        private List<UserData> data;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class UserData {
        private String email;
        private String userId;
        private String name;
        private String avatar;
    }
}

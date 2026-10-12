package com.techmap.roadmap.enums;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public enum EAccessStatusRoadmap {
    PUBLIC(2, "PUBLIC"),
    GROUP(3, "GROUP"),
    ALL(4, "ALL");

    private final int code;
    private final String label;

    EAccessStatusRoadmap(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public static String getLabelByCode(int code) {
        return Arrays.stream(values())
                .filter(e -> e.code == code)
                .map(EAccessStatusRoadmap::getLabel)
                .findFirst()
                .orElse(null);
    }

    public static EAccessStatusRoadmap fromCode(int code) {
        return Arrays.stream(values())
                .filter(e -> e.code == code)
                .findFirst()
                .orElse(null); // hoặc throw exception nếu muốn bắt buộc có
    }
}

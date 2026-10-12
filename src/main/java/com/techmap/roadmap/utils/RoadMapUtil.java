package com.techmap.roadmap.utils;

import com.techmap.roadmap.entity.RoadMap;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;

@Slf4j
public class RoadMapUtil {
    public static boolean checkOwner(String userId, RoadMap roadMap) {
        log.info(roadMap.getOwnerId());
        if (!Objects.equals(userId, roadMap.getOwnerId())) {
            return false;
        }
        return true;
    }

    public static void checkIsNotOwner(String userId, RoadMap roadMap) {
        if (userId.equals(roadMap.getOwnerId())) {
            throw new AppException(ErrorCode.CANNOT_SET_OWNER_ID_FOR_PERMISSION);
        }
    }
}

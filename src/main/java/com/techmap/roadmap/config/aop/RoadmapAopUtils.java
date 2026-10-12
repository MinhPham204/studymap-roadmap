package com.techmap.roadmap.config.aop;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.BeanWrapperImpl;

import java.util.Arrays;

public class RoadmapAopUtils {
  public static String resolveRoadmapId(JoinPoint joinPoint, String roadmapIdParam) {
    Object value = resolve(joinPoint, roadmapIdParam);
    if (value == null) {
      throw new RuntimeException("Cannot resolve roadmapId param");
    }
    return value.toString();
  }

  public static Object resolve(JoinPoint joinPoint, String roadmapIdParam) {
    MethodSignature signature = (MethodSignature) joinPoint.getSignature();
    String[] paramNames = signature.getParameterNames();
    Object[] args = joinPoint.getArgs();
    String[] tokens = roadmapIdParam.split("\\.");
    String rootParam = tokens[0];

    for (int i = 0; i < paramNames.length; i++) {
      if (paramNames[i].equals(rootParam)) {
        Object value = args[i];
        if (tokens.length > 1) {
          return getNestedProperty(value, Arrays.copyOfRange(tokens, 1, tokens.length));
        }
        return value;
      }
    }
    throw new RuntimeException("Cannot resolve roadmapId param");
  }

  private static Object getNestedProperty(Object target, String[] properties) {
    Object current = target;
    for (String property : properties) {
      if (current == null) {
        return null;
      }
      BeanWrapperImpl wrapper = new BeanWrapperImpl(current);
      current = wrapper.getPropertyValue(property);
    }
    return current;
  }
}

package com.techmap.roadmap.repository.impl;
public interface RoadMapRevisionWriter<T> {
    <S extends T> S save(S entity);
    <S extends T> java.util.List<S> saveAll(Iterable<S> entities);
}

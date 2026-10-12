package com.techmap.roadmap.repository;

import com.techmap.shared.entity.BaseDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.List;
import java.util.Optional;

@NoRepositoryBean
public interface BaseRepository<T extends BaseDocument, ID> extends MongoRepository<T, ID> {
    List<T> findAllByIsDeletedFalse();

    default void softDelete(T document) {
        document.setIsDeleted(true);
        save(document);
    }

    default void softDeletedById(ID id) {
        findById(id).ifPresent(this::softDelete);
    }
}

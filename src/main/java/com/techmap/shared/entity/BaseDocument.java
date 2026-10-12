package com.techmap.shared.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.*;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.util.Date;

@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public abstract class BaseDocument {

    @MongoId
    String id;

    @CreatedDate
    @Field("created_date")
    Date createdDate;

    @LastModifiedDate
    @Field("updated_date")
    Date updatedDate;

    @Field("is_deleted")
    Boolean isDeleted = false;
}

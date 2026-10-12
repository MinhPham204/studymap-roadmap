package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "GlossaryEntry")
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndexes({
    @CompoundIndex(name = "idx_glossary_roadmap_list", def = "{'roadmap_id': 1, 'is_deleted': 1, 'normalized_term': 1, 'created_date': 1}"),
    @CompoundIndex(name = "idx_glossary_roadmap_term_state", def = "{'roadmap_id': 1, 'normalized_term': 1, 'is_deleted': 1}")
})
public class GlossaryEntry extends BaseDocument {

  @NotBlank(message = "Roadmap ID cannot be blank")
  @Indexed
  @Field("roadmap_id")
  String roadmapId;

  @NotBlank(message = "Term cannot be blank")
  @Size(max = 120, message = "Term cannot exceed 120 characters")
  String term;

  @NotBlank(message = "Normalized term cannot be blank")
  @Field("normalized_term")
  String normalizedTerm;

  @NotBlank(message = "Definition cannot be blank")
  @Size(max = 4000, message = "Definition cannot exceed 4,000 characters")
  String definition;

  @NotBlank(message = "Creator ID cannot be blank")
  @Field("created_by")
  String createdBy;
}

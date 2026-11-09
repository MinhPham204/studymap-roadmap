package com.techmap.roadmap.service.impl;

import com.mongodb.client.MongoCollection;
import com.techmap.roadmap.dto.response.roadmap.AdminRoadmapMetadata;
import com.techmap.roadmap.dto.response.roadmap.AdminRoadmapMetadataPage;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AdminRoadmapOverviewService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final String ROADMAPS = "RoadMap";
    private final MongoTemplate mongoTemplate;

    public AdminRoadmapMetadataPage search(String ownerId, String search, EAccessStatusRoadmap visibility,
                                           String state, Instant updatedFrom, Instant updatedTo,
                                           int page, int size) {
        return search(ownerId, search, visibility == null ? null : visibility.name(), state, updatedFrom, updatedTo, page, size);
    }

    public AdminRoadmapMetadataPage search(String ownerId, String search, String visibility,
                                           String state, Instant updatedFrom, Instant updatedTo,
                                           int page, int size) {
        validate(page, size, state, updatedFrom, updatedTo);
        List<Document> filtered = filteredStages(ownerId, search, visibility, state, updatedFrom, updatedTo);
        MongoCollection<Document> collection = mongoTemplate.getCollection(ROADMAPS);
        Document countResult = collection.aggregate(append(filtered, new Document("$count", "total"))).first();
        long total = countResult == null ? 0 : countResult.get("total", Number.class).longValue();
        List<Document> dataPipeline = new ArrayList<>(filtered);
        dataPipeline.add(new Document("$sort", new Document("adminUpdatedAt", -1).append("_id", 1)));
        dataPipeline.add(new Document("$skip", (long) page * size));
        dataPipeline.add(new Document("$limit", size));
        dataPipeline.add(draftMetricsLookup());
        dataPipeline.add(publishedMetricsLookup());
        dataPipeline.add(projectMetadata());
        List<AdminRoadmapMetadata> rows = collection.aggregate(dataPipeline)
                .map(this::toMetadata).into(new ArrayList<>());
        return new AdminRoadmapMetadataPage(rows, total, page, size,
                total == 0 ? 0 : (int) Math.ceil((double) total / size));
    }

    private List<Document> filteredStages(String ownerId, String search, String visibility,
                                         String state, Instant updatedFrom, Instant updatedTo) {
        Document match = new Document("is_deleted", false);
        if (ownerId != null && !ownerId.isBlank()) match.put("ownerId", ownerId.trim());
        if (visibility != null && !visibility.isBlank()) {
            String normalized = visibility.trim().toUpperCase();
            if ("PRIVATE".equals(normalized)) match.put("scope", new Document("$ne", EAccessStatusRoadmap.PUBLIC.name()));
            else match.put("scope", EAccessStatusRoadmap.valueOf(normalized).name());
        }
        if (search != null && !search.isBlank()) {
            String pattern = Pattern.quote(search.trim());
            match.put("$or", List.of(new Document("name", new Document("$regex", pattern).append("$options", "i")),
                    new Document("ownerId", new Document("$regex", pattern).append("$options", "i"))));
        }
        List<Document> stages = new ArrayList<>();
        stages.add(new Document("$match", match));
        stages.add(lookupStatus("RoadmapDraft", "draftLookup", "updatedAt"));
        stages.add(lookupStatus("RoadmapPublishedCurrent", "publishedLookup", "publishedAt"));
        stages.add(new Document("$addFields", new Document("hasDraft",
                        new Document("$gt", List.of(new Document("$size", "$draftLookup"), 0)))
                .append("hasPublished", new Document("$gt", List.of(new Document("$size", "$publishedLookup"), 0)))
                .append("adminUpdatedAt", new Document("$max", List.of(
                        new Document("$ifNull", List.of("$updated_date", new Date(0))),
                        new Document("$ifNull", List.of(new Document("$arrayElemAt", List.of("$draftLookup.updatedAt", 0)), new Date(0))),
                        new Document("$ifNull", List.of(new Document("$arrayElemAt", List.of("$publishedLookup.publishedAt", 0)), new Date(0))))))));
        if ("DRAFT".equalsIgnoreCase(state)) stages.add(new Document("$match", new Document("hasDraft", true)));
        if ("PUBLISHED".equalsIgnoreCase(state)) stages.add(new Document("$match", new Document("hasPublished", true)));
        if (updatedFrom != null || updatedTo != null) {
            Document dateMatch = new Document();
            if (updatedFrom != null) dateMatch.put("$gte", Date.from(updatedFrom));
            if (updatedTo != null) dateMatch.put("$lte", Date.from(updatedTo));
            stages.add(new Document("$match", new Document("adminUpdatedAt", dateMatch)));
        }
        return stages;
    }

    private Document lookupStatus(String collection, String alias, String timestampField) {
        Document project = new Document("_id", 0).append(timestampField, 1);
        return new Document("$lookup", new Document("from", collection).append("localField", "_id")
                .append("foreignField", "_id").append("pipeline", List.of(new Document("$project", project)))
                .append("as", alias));
    }

    private Document draftMetricsLookup() {
        return metricsLookup("RoadmapDraft", "draftMetrics", false);
    }

    private Document publishedMetricsLookup() {
        return metricsLookup("RoadmapPublishedCurrent", "publishedMetrics", false);
    }

    private Document metricsLookup(String collection, String alias, boolean includeRootResources) {
        Document resourceCount = nodeResourceCount();
        if (includeRootResources) {
            resourceCount = new Document("$add", List.of(
                    new Document("$size", new Document("$ifNull", List.of("$resources", List.of()))),
                    resourceCount));
        }
        List<Document> pipeline = List.of(
                new Document("$project", new Document("_id", 0).append("resourceCount", resourceCount)));
        return new Document("$lookup", new Document("from", collection).append("localField", "_id")
                .append("foreignField", "_id").append("pipeline", pipeline).append("as", alias));
    }

    private Document nodeResourceCount() {
        return new Document("$sum", new Document("$map", new Document("input",
                new Document("$ifNull", List.of("$nodes", List.of()))).append("as", "node")
                .append("in", new Document("$size", new Document("$ifNull", List.of("$$node.resources", List.of()))))));
    }

    private Document projectMetadata() {
        Document draftNestedCount = new Document("$arrayElemAt", List.of("$draftMetrics.resourceCount", 0));
        Document publishedCount = new Document("$arrayElemAt", List.of("$publishedMetrics.resourceCount", 0));
        Document rootResourceCount = new Document("$size", new Document("$ifNull", List.of("$resources", List.of())));
        Document projection = new Document("_id", 0).append("roadmapId", "$_id")
                .append("ownerId", 1).append("name", 1).append("visibility", "$scope")
                .append("hasDraft", 1).append("hasPublished", 1).append("updatedAt", "$adminUpdatedAt")
                .append("draftResourceCount", new Document("$add", List.of(rootResourceCount,
                        new Document("$ifNull", List.of(draftNestedCount, 0)))))
                .append("publishedResourceCount", new Document("$ifNull", List.of(publishedCount, 0)));
        return new Document("$project", projection);
    }

    private AdminRoadmapMetadata toMetadata(Document document) {
        Date updatedAt = document.getDate("updatedAt");
        return new AdminRoadmapMetadata(document.getString("roadmapId"), document.getString("ownerId"),
                document.getString("name"), document.getString("visibility"),
                Boolean.TRUE.equals(document.getBoolean("hasDraft")), Boolean.TRUE.equals(document.getBoolean("hasPublished")),
                updatedAt == null ? null : updatedAt.toInstant(),
                document.get("draftResourceCount", Number.class).intValue(),
                document.get("publishedResourceCount", Number.class).intValue());
    }

    private List<Document> append(List<Document> stages, Document last) {
        List<Document> result = new ArrayList<>(stages);
        result.add(last);
        return result;
    }

    private void validate(int page, int size, String state, Instant updatedFrom, Instant updatedTo) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE
                || state != null && !state.isBlank() && !List.of("DRAFT", "PUBLISHED").contains(state.toUpperCase())
                || updatedFrom != null && updatedTo != null && updatedFrom.isAfter(updatedTo)) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }
}

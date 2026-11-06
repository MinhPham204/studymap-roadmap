/**
 * ROADMAP-DB -- tai lieu cau truc MongoDB theo source Roadmap Service.
 * Xem truc quan: node roadmap-service/src/main/resources/db/mongo/roadmap-db.js
 * Doc file bang editor de xem collections, fields, enums, embedded va indexes.
 *
 * File chi doc/in tai lieu: KHONG ket noi DB, KHONG tao/xoa collections/indexes,
 * KHONG chen du lieu. Khong phai SQL, khong phai data dump hay migration.
 * Khong tu dong thuc thi boi Spring Boot. Khong ap them JSON Schema validator.
 *
 * Nguon: com/techmap/{roadmap,learning}/entity/*.java,
 * shared/entity/BaseDocument.java va cac enums tuong ung.
 * Snapshot metadata/indexes cua memap-mongo.roadmap-db: 2026-10-21 (snapshot cu).
 * Co 21 collection theo source Roadmap/learning, 7 collection/10 document trong
 * live snapshot cu. Cac collection moi duoc mo ta theo source chua chac da ton tai
 * tren roadmap-db; MongoDB tao collection khi ghi document dau tien.
 *
 * Spring Data luu enum bang ten String; Date va LocalDateTime duoc map sang
 * BSON Date (LocalDateTime phu thuoc timezone converter). BigDecimal: xem
 * converter cua Spring Data/runtime, khong tu gia dinh Decimal128.
 * @MongoId String trong BaseDocument khac @Id String trong BaseModel:
 * @Id co the chuyen String hop le thanh ObjectId; khong ep tat ca ID la UUID.
 * @Transient khong duoc luu; _class co the duoc Spring Data them vao document.
 * Default duoi day la default Java/Lombok, khong phai server-side DB default.
 */

const baseDocument = {
  _id: "String -- @MongoId; Java field id",
  created_date: "Date -- @CreatedDate",
  updated_date: "Date -- @LastModifiedDate",
  is_deleted: "Boolean -- mac dinh false"
};
const baseModel = {
  _id: "String trong Java -- @Id; co the luu ObjectId",
  created_at: "LocalDateTime -> Date -- @CreatedDate",
  updated_at: "LocalDateTime -> Date -- @LastModifiedDate",
  deleted: "Boolean -- mac dinh false",
  deleted_at: "LocalDateTime -> Date",
  deleted_by: "String"
};

const idx = (name, key, options = {}) => ({ name, key, ...options });
const model = (source, base, fields, declaredIndexes = [], notes = []) => ({
  source,
  fields: { ...base, ...fields },
  declaredIndexes,
  notes
});

const database = {
  name: "roadmap-db",
  engine: "MongoDB 7",
  container: "memap-mongo",
  uri: {
    docker: "mongodb://mongodb:27017/roadmap-db?directConnection=true",
    local: "mongodb://localhost:27017/roadmap-db?directConnection=true"
  },
  enums: {
    EAccessStatusRoadmap: ["PUBLIC", "GROUP", "ALL"],
    ECreationSource: ["MANUAL", "AI_GENERATED", "AI_ASSISTED"],
    ENodeType: ["NO_TOPIC_NODE", "TOPIC_NODE"],
    ENodeStatus: ["PENDING", "IN_PROGRESS", "DONE", "SKIP"],
    ERoadMapPermission: ["EDIT", "VIEW", "OWNER"],
    "roadmap.ERole": ["STUDENT", "TEACHER"],
    EReactionContent: ["LIKE", "DISLIKE", "LOVE", "HAHA", "WOW", "SAD", "ANGRY", "STAR"],
    EImportJobStatus: ["PENDING", "PROCESSING", "COMPLETED", "FAILED", "PARTIAL"],
    EAssignmentType: ["FILE_UPLOAD", "TEXT_SUBMISSION"],
    ESubmissionStatus: ["SUBMITTED", "PENDING", "GRADED"],
    QuestionType: ["MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER"],
    "FlashcardStudySession.Status": ["IN_PROGRESS", "COMPLETED"],
    "FlashcardStudySession.Rating": ["NOT_YET", "HARD", "REMEMBERED"]
  },

  // Embedded documents: KHONG tao collection rieng cho cac kieu nay.
  embedded: {
    Node: {
      nodeId: "String", label: "String", content: "String",
      nodeType: "String enum ENodeType", resources: "ResourceNode[]",
      style: "Object -- Map<String,Object>"
    },
    Edge: { edgeId: "String", source: "String (nodeId)", target: "String (nodeId)", style: "Object" },
    ResourceNode: { title: "String", url: "String" },
    RoadmapResource: {
      id: "String", fileId: "String", url: "String", title: "String", type: "String",
      addedAt: "Date", addedBy: "String"
    },
    RoadMapAccessPermission: {
      userId: "String", permission: "String enum ERoadMapPermission -- mac dinh VIEW",
      role: "String enum roadmap.ERole | null"
    },
    Option: {
      ...baseModel, question_id: "String", option_text: "String",
      is_correct: "Boolean -- mac dinh false", order_index: "Integer"
    },
    AttemptAnswer: {
      ...baseModel, question: "Question snapshot", selected_option: "Option snapshot",
      text_answer: "String", is_correct: "Boolean -- mac dinh false"
    },
    "FlashcardSet.Card": {
      id: "String (field thuong, khong co @Id)", frontContent: "String", backContent: "String",
      hint: "String", orderIndex: "Integer"
    },
    "FlashcardStudySession.CardProgress": {
      cardId: "String", rating: "String enum FlashcardStudySession.Rating",
      reviewCount: "Integer", lastReviewedAt: "LocalDateTime -> Date"
    },
    "ExcelImportJob.ImportError": { rowIndex: "int", email: "String", errorMessage: "String" }
  },

  collections: {
    RoadMap: model("roadmap/entity/RoadMap.java", baseDocument, {
      ownerId: "String -- Keycloak user ID", name: "String", description: "String",
      nodes: "Node[] -- mac dinh []", edges: "Edge[] -- mac dinh []",
      scope: "String enum EAccessStatusRoadmap -- mac dinh GROUP",
      permissions: "RoadMapAccessPermission[] -- mac dinh []",
      imageUrl: "String -- mac dinh rong", creationSource: "String enum ECreationSource -- mac dinh MANUAL",
      category: "DBRef -> RoadMapCategory", resources: "RoadmapResource[] -- mac dinh []"
    }, [
      idx("idx_roadmap_owner", { ownerId: 1, is_deleted: 1 }),
      idx("idx_roadmap_scope", { scope: 1, is_deleted: 1 }),
      idx("idx_roadmap_permission_user", { "permissions.userId": 1, is_deleted: 1 }),
      idx("idx_roadmap_node", { "nodes.nodeId": 1, is_deleted: 1 })
    ], [
      "RoadMapAccessPermission co @Document(collection=RoadMap) nhung duoc nhung trong permissions; khong phai collection thu 17.",
      "EAccessStatusRoadmap co API code PUBLIC=2/GROUP=3/ALL=4; day khong phai ordinal/DB type."
    ]),
    RoadMapCategory: model("roadmap/entity/RoadmapCategory.java", baseDocument, {
      name: "String -- @Indexed(unique=true)", description: "String"
    }, [idx("name_1", { name: 1 }, { unique: true })]),
    RoadmapDraft: model("roadmap/entity/RoadmapDraft.java", {}, {
      _id: "String -- @Id; bang roadmapId de moi roadmap co mot Draft hien hanh",
      roadmapId: "String -> RoadMap._id (logic)", name: "String", description: "String",
      nodes: "Node[] embedded -- mac dinh []", edges: "Edge[] embedded -- mac dinh []",
      category: "RoadmapCategoryResponse embedded", checkpointSequence: "long -- mac dinh 0",
      checkpointId: "String", updatedAt: "Instant -> BSON Date"
    }, [], [
      "Draft mutable, tach khoi RoadMap graph ma learner dang doc; REST doc Draft va Hocuspocus/Redis checkpoint cap nhat collection nay.",
      "Khong co version document cho tung autosave. _id duoc dat bang roadmapId."
    ]),
    RoadmapDraftCheckpoint: model("roadmap/entity/RoadmapDraftCheckpoint.java", {}, {
      _id: "String -- @Id; requestKey = roadmapId + ':' + publishRequestId",
      roadmapId: "String -> RoadMap._id (logic)", publishRequestId: "String",
      checkpointId: "String", checkpointSequence: "long", stateVector: "String (Base64)",
      name: "String", description: "String", nodes: "Node[] embedded", edges: "Edge[] embedded",
      category: "RoadmapCategoryResponse embedded", createdAt: "Instant -> BSON Date"
    }, [], [
      "Snapshot checkpoint staging bat bien cho mot Publish dang xu ly; khong phai lich su version.",
      "Duoc doc de tao RoadmapPublishedVersion va xoa sau Publish thanh cong; checkpoint het han co cleanup."
    ]),
    RoadmapPublishedVersion: model("roadmap/entity/RoadmapPublishedVersion.java", {}, {
      _id: "String -- @Id; roadmapVersionId",
      roadmapId: "String -> RoadMap._id (logic)", requestKey: "String -- roadmapId:publishRequestId",
      publishRequestId: "String -- idempotency key trong roadmap",
      checkpointId: "String", checkpointSequence: "long", versionNumber: "long",
      name: "String", description: "String", nodes: "Node[] embedded snapshot", edges: "Edge[] embedded snapshot",
      category: "RoadmapCategoryResponse embedded snapshot", publishedBy: "String (user ID)",
      publishedAt: "Instant -> BSON Date"
    }, [
      idx("idx_roadmap_version_request", { requestKey: 1 }, { unique: true }),
      idx("idx_roadmap_version_order", { roadmapId: 1, versionNumber: -1 })
    ], ["Published snapshot bat bien; sua Draft sau nay khong sua version nay."]),
    RoadmapPublishedCurrent: model("roadmap/entity/RoadmapPublishedCurrent.java", {}, {
      _id: "String -- @Id; chinh la roadmapId",
      migrationId: "String", publishEventId: "String", publishRequestId: "String",
      checkpointId: "String", checkpointSequence: "long", name: "String", description: "String",
      nodes: "Node[] embedded", edges: "Edge[] embedded",
      attachments: "RoadmapActivityAttachment[] embedded",
      category: "RoadmapCategoryResponse embedded", publishedBy: "String", publishedAt: "Instant -> BSON Date",
      lastPublishRequestKey: "String", lastPublishDeliveryStatus: "String",
      lastPublishChanges: "RoadmapPublishEvent.Change[] embedded",
      placementResolutions: "PlacementResolution[] embedded", outboxEntries: "OutboxEntry[] embedded"
    }, [], ["Nguon Published hien hanh learner-facing; _id duoc dat bang roadmapId.",
      "Publish thay document nay; khong phai full history/version picker."]),
    RoadmapPublishEvent: model("roadmap/entity/RoadmapPublishEvent.java", {}, {
      _id: "String -- @Id", roadmapId: "String", migrationId: "String", publishRequestId: "String",
      actorId: "String", checkpointId: "String", checkpointSequence: "long", createdAt: "Instant -> BSON Date",
      deliveryStatus: "String", eventType: "String", previousPublishEventId: "String",
      publishedEventId: "String", basePublishEventId: "String", affectedAllocationIds: "String[]",
      changes: "Change[] embedded"
    }, [idx("idx_roadmap_publish_request", { roadmapId: 1, publishRequestId: 1 }, { unique: true })],
      ["Audit/idempotency/outbox event gon; khong chua graph roadmap."]),
    RoadmapVersionSequence: model("roadmap/entity/RoadmapVersionSequence.java", {}, {
      _id: "String -- @Id; bang roadmapId", roadmapId: "String",
      sequence: "long -- counter versionNumber cua roadmap"
    }, [], ["Counter ky thuat, moi roadmap co mot document; khong chua noi dung roadmap."]),
    ClassRoadmapAllocation: model("classes/ClassRoadmapAllocation.java", {}, {
      _id: "String -- @Id; allocationId", classId: "String -> Classroom._id (logic)",
      roadmapId: "String -> RoadMap._id (logic)",
      assignedBy: "String (teacher user ID)", createdAt: "Instant -> BSON Date",
      updatedAt: "Instant -> BSON Date"
    }, [idx("idx_class_roadmap_allocation", { classId: 1, roadmapId: 1 })], [
      "Allocation moi va cu tham chieu roadmapId; luong hien hanh doc RoadmapPublishedCurrent.",
      "roadmapVersionId chi con tren record legacy neu record do da luu truong nay."
    ]),
    ClassActivityPlacement: model("classes/ClassActivityPlacement.java", {}, {
      _id: "String -- @Id", logicalActivityId: "String", overridesSharedActivity: "Boolean",
      allocationId: "String", roadmapId: "String", scope: "String enum RoadmapActivityAttachment.Scope",
      nodeId: "String", assetType: "String enum RoadmapActivityAttachment.AssetType", assetId: "String",
      position: "int", createdBy: "String", createdAt: "Instant -> BSON Date", updatedAt: "Instant -> BSON Date",
      active: "Boolean -- mac dinh true", events: "ChangeEvent[] embedded"
    }, [idx("idx_allocation_activity_placement", { allocationId: 1, active: 1, position: 1 })],
      ["Activity placement rieng theo allocation; event lich su duoc embed trong document."]),
    LearningRedoRequirement: model("learning/entity/LearningRedoRequirement.java", {}, {
      _id: "String -- @Id", allocationId: "String", roadmapId: "String", logicalActivityId: "String",
      changeEventId: "String", studentId: "String", assetId: "String",
      assetType: "String enum RoadmapActivityAttachment.AssetType", requestedBy: "String", reason: "String",
      createdAt: "Instant -> BSON Date", status: "String enum Status -- mac dinh PENDING",
      notificationStatus: "String -- mac dinh PENDING", completedResultId: "String", completedAt: "Instant -> BSON Date"
    }, [idx("idx_redo_allocation_activity_event_student",
      { allocationId: 1, logicalActivityId: 1, changeEventId: 1, studentId: 1 }, { unique: true })]),
    NodeProgressTracking: model("roadmap/entity/NodeProgressTracking.java", baseDocument, {
      nodeId: "String", roadmapId: "String", userId: "String",
      allocationId: "String -> ClassRoadmapAllocation._id (logic; null voi du lieu/luong legacy)",
      roadmapVersionId: "String -> RoadmapPublishedVersion._id (logic; null voi du lieu/luong legacy)",
      trackingStatus: "String enum ENodeStatus -- mac dinh PENDING"
    }, [idx("idx_node_progress_user_roadmap", { userId: 1, roadmapId: 1 })], [
      "Progress class scope theo learner + roadmap + allocation + version; khong chuyen progress sang version moi.",
      "Index hien khai bao chi gom userId/roadmapId; allocationId/roadmapVersionId chua co index rieng."
    ]),
    RoadmapFocusTracking: model("roadmap/entity/RoadmapFocusTracking.java", baseDocument, {
      userId: "String", roadmapId: "String", claimTargetMinutes: "Integer -- mac dinh 0",
      focusedMinutes: "Integer -- mac dinh 0"
    }),
    RoadmapNote: model("roadmap/entity/RoadmapNote.java", baseDocument, {
      roadmap_id: "String -- Java roadmapId; @NotBlank; @Indexed",
      user_id: "String -- Java userId; @NotBlank; @Indexed",
      content: "String -- @NotBlank; @Size(max=50000)"
    }, [
      idx("roadmap_id_1", { roadmap_id: 1 }), idx("user_id_1", { user_id: 1 }),
      idx("idx_roadmap_note_user_unique", { roadmapId: 1, userId: 1 }, { unique: true }),
      idx("idx_roadmap_note_list", { roadmapId: 1, is_deleted: 1, created_date: -1 })
    ], ["Compound key o day chep dung def trong annotation; Spring Data index resolver co the map Java property roadmapId/userId sang roadmap_id/user_id. Khong dung truc tiep def nhu lenh MongoDB."]),
    GlossaryEntry: model("roadmap/entity/GlossaryEntry.java", baseDocument, {
      roadmap_id: "String -- @NotBlank; @Indexed", term: "String -- @NotBlank; max 120",
      normalized_term: "String -- @NotBlank", definition: "String -- @NotBlank; max 4000",
      created_by: "String -- @NotBlank"
    }, [
      idx("roadmap_id_1", { roadmap_id: 1 }),
      idx("idx_glossary_roadmap_list", { roadmap_id: 1, is_deleted: 1, normalized_term: 1, created_date: 1 }),
      idx("idx_glossary_roadmap_term_state", { roadmap_id: 1, normalized_term: 1, is_deleted: 1 })
    ]),
    Comment: model("roadmap/entity/Comment.java", baseDocument, {
      roadmapId: "String", nodeId: "String -- chi ghi khi non-null",
      replyTo: "String -- chi ghi khi non-null", userId: "String", content: "String"
    }, [
      idx("idx_comment_roadmap_active_created", { roadmapId: 1, is_deleted: 1, created_date: 1 }),
      idx("idx_comment_node_active_created", { roadmapId: 1, nodeId: 1, is_deleted: 1, created_date: 1 })
    ]),
    Reaction: model("roadmap/entity/Reaction.java", baseDocument, {
      userId: "String", content: "String enum EReactionContent",
      roadmapId: "String -- chi ghi khi non-null", commentId: "String -- chi ghi khi non-null"
    }, [
      idx("idx_reaction_roadmap_active_created", { roadmapId: 1, is_deleted: 1, created_date: 1 }),
      idx("idx_reaction_comment_active_created", { commentId: 1, is_deleted: 1, created_date: 1 }),
      idx("ux_reaction_user_roadmap", { userId: 1, roadmapId: 1 }, { unique: true, sparse: true }),
      idx("ux_reaction_user_comment", { userId: 1, commentId: 1 }, { unique: true, sparse: true })
    ], ["Unique sparse compound indexes chi duoc mo ta; khong tu dong tao/khong thay bang partial index."]),
    ExcelImportJob: model("roadmap/entity/ExcelImportJob.java", {}, {
      _id: "String trong Java -- @Id", roadmap_id: "String -- @Indexed",
      requested_by: "String -- @Indexed", status: "String enum EImportJobStatus -- mac dinh PENDING",
      total_rows: "int -- mac dinh 0", success_count: "int -- mac dinh 0", failure_count: "int -- mac dinh 0",
      errors: "ExcelImportJob.ImportError[] -- mac dinh []",
      created_at: "LocalDateTime -> Date -- @CreatedDate", completed_at: "LocalDateTime -> Date"
    }, [idx("roadmap_id_1", { roadmap_id: 1 }), idx("requested_by_1", { requested_by: 1 })]),
    Assignment: model("learning/entity/Assignment.java", baseDocument, {
      roadmap_id: "String -- @Indexed", allocation_id: "String -> ClassRoadmapAllocation._id (logic; nullable cho luong legacy)",
      roadmap_version_id: "String -> RoadmapPublishedVersion._id (logic; version resolve tu allocation)",
      teacher_id: "String", title: "String", description: "String",
      type: "String enum EAssignmentType", visible: "boolean -- mac dinh false",
      start_date: "Date", end_date: "Date", file_url: "String"
    }, [
      idx("roadmap_id_1", { roadmap_id: 1 }),
      idx("idx_assignment_roadmap_list", { roadmap_id: 1, is_deleted: 1, created_date: -1 }),
      idx("idx_assignment_teacher_list", { teacher_id: 1, is_deleted: 1, created_date: -1 })
    ]),
    AssignmentSubmission: model("learning/entity/AssignmentSubmission.java", baseDocument, {
      assignment_id: "String -- @Indexed", roadmap_id: "String",
      allocation_id: "String -- copy tu Assignment; nullable cho luong legacy",
      roadmap_version_id: "String -- copy tu Assignment de giu version da giao",
      student_id: "String", student_name: "String",
      text_content: "String", file_ids: "String[] -- mac dinh []",
      file_urls: "String[] -- Java legacyFileUrls; mac dinh []",
      status: "String enum ESubmissionStatus -- mac dinh PENDING", grade: "Integer", feedback: "String", submitted_at: "Date"
    }, [
      idx("assignment_id_1", { assignment_id: 1 }),
      idx("idx_submission_assignment_student_unique", { assignment_id: 1, student_id: 1 }, { unique: true }),
      idx("idx_submission_assignment_list", { assignment_id: 1, is_deleted: 1, submitted_at: -1 })
    ]),
    Quiz: model("learning/entity/Quiz.java", baseModel, {
      title: "String", description: "String", teacher_id: "String", roadmap_id: "String", node_id: "String",
      visible: "Boolean -- mac dinh true", start_date: "LocalDateTime -> Date", end_date: "LocalDateTime -> Date",
      duration_minutes: "Integer", max_attempts: "Integer", questions: "Question[] embedded -- mac dinh []"
    }, [
      idx("idx_quiz_teacher", { teacher_id: 1, deleted: 1, created_at: -1 }),
      idx("idx_quiz_roadmap", { roadmap_id: 1, visible: 1, deleted: 1 }),
      idx("idx_quiz_node", { node_id: 1, visible: 1, deleted: 1 })
    ]),
    Question: model("learning/entity/Question.java", baseModel, {
      quiz_id: "String", question_text: "String", question_type: "String enum QuestionType",
      points: "Integer -- mac dinh 1", order_index: "Integer", code_snippet: "String", image_url: "String",
      explanation: "String", correct_answer: "String", options: "Option[] embedded -- mac dinh []"
    }, [idx("idx_question_quiz", { quiz_id: 1, deleted: 1, order_index: 1 })], ["Java field quiz la @Transient; khong luu."]),
    QuizAttempt: model("learning/entity/QuizAttempt.java", baseModel, {
      quiz_id: "String", allocation_id: "String -> ClassRoadmapAllocation._id (logic; nullable cho luong legacy)",
      roadmap_version_id: "String -> RoadmapPublishedVersion._id (logic; resolve tu allocation)",
      quiz: "Quiz embedded snapshot", student_id: "String", student_name: "String",
      score: "Java BigDecimal -- BSON representation phu thuoc Spring Data converter",
      completion_time_seconds: "Integer", attempt_number: "Integer", is_passed: "Boolean",
      started_at: "LocalDateTime -> Date", submitted_at: "LocalDateTime -> Date",
      saved_answers_json: "String chua JSON", flagged_question_ids_json: "String chua JSON",
      current_question_index: "Integer -- mac dinh 0", answers: "AttemptAnswer[] embedded -- mac dinh []"
    }, [
      idx("idx_attempt_quiz_student", { "quiz.id": 1, student_id: 1, deleted: 1 }),
      idx("idx_attempt_quizid_student", { quiz_id: 1, student_id: 1, deleted: 1 }),
      idx("idx_attempt_student", { student_id: 1, deleted: 1, started_at: -1 })
    ], [
      "quiz.id la key Java trong annotation, co the map sang quiz._id.",
      "Live snapshot co idx_attempt_quizid_student tren quiz._id, KHAC key quiz_id ma initializer hien tai yeu cau. File chi ghi nhan, khong tu sua index.",
      "AttemptAnswer.attempt la @Transient, khong luu; getFormattedCompletionTime() la method tinh toan."
    ]),
    FlashcardSet: model("learning/entity/FlashcardSet.java", baseModel, {
      title: "String", description: "String", teacher_id: "String", roadmap_id: "String", node_id: "String",
      visible: "Boolean -- mac dinh false", start_date: "LocalDateTime -> Date", end_date: "LocalDateTime -> Date",
      cards: "FlashcardSet.Card[] -- mac dinh []"
    }, [
      idx("idx_flashcard_teacher", { teacher_id: 1, deleted: 1, created_at: -1 }),
      idx("idx_flashcard_roadmap", { roadmap_id: 1, visible: 1, deleted: 1 })
    ]),
    FlashcardStudySession: model("learning/entity/FlashcardStudySession.java", baseModel, {
      set_id: "String", student_id: "String", status: "String enum FlashcardStudySession.Status -- mac dinh IN_PROGRESS",
      current_index: "Integer -- mac dinh 0", started_at: "LocalDateTime -> Date", completed_at: "LocalDateTime -> Date",
      progress: "FlashcardStudySession.CardProgress[] -- mac dinh []"
    }, [
      idx("idx_flashcard_session_student", { student_id: 1, set_id: 1, status: 1 }),
      idx("idx_flashcard_session_set", { set_id: 1, completed_at: -1 })
    ])
  },

  relationships: [
    "RoadMap.category --DBRef--> RoadMapCategory._id",
    "RoadMap.nodes / edges / permissions / resources la embedded documents, khong co FK.",
    "Edge.source / target -> RoadMap.nodes.nodeId (logic)",
    "RoadmapDraft._id / roadmapId -> RoadMap._id; mot Draft hien hanh cho mot roadmap.",
    "RoadmapDraftCheckpoint.roadmapId -> RoadMap._id; checkpointId/sequence xac dinh snapshot duoc chot.",
    "RoadmapPublishedVersion.roadmapId -> RoadMap._id; moi version chua snapshot nodes/edges/category rieng.",
    "RoadmapVersionSequence._id -> RoadMap._id; cap so version cho roadmap.",
    "ClassRoadmapAllocation.classId -> Classroom._id; roadmapId -> RoadMap._id; luong hien hanh doc RoadmapPublishedCurrent.",
    "RoadmapPublishedCurrent._id -> RoadMap._id; publishEventId -> RoadmapPublishEvent (logic).",
    "ClassActivityPlacement allocationId -> ClassRoadmapAllocation._id; scope/nodeId/assetId xac dinh noi dung rieng allocation.",
    "LearningRedoRequirement allocationId -> ClassRoadmapAllocation._id; logicalActivityId/changeEventId xac dinh yeu cau lam lai.",
    "NodeProgressTracking, RoadmapFocusTracking, RoadmapNote, GlossaryEntry, Comment, Reaction, ExcelImportJob -> RoadMap._id (logic)",
    "NodeProgressTracking.allocationId/roadmapVersionId -> allocation/version (logic); du lieu cu co the null.",
    "Comment.replyTo -> Comment._id; Reaction.commentId -> Comment._id (logic)",
    "Assignment.roadmap_id -> RoadMap._id; allocation_id neu co scope assignment vao allocation.",
    "AssignmentSubmission.assignment_id -> Assignment._id; allocation_id ghi scope allocation neu co.",
    "Quiz.roadmap_id -> RoadMap._id; Quiz.node_id -> RoadMap.nodes.nodeId (logic)",
    "Question.quiz_id -> Quiz._id; Question.options nhung Option; Quiz.questions nhung Question.",
    "QuizAttempt.quiz_id -> Quiz._id; allocation_id scope attempt; roadmap_version_id chi giu cho record legacy; quiz/question/selected_option luu snapshot embedded.",
    "FlashcardSet.roadmap_id -> RoadMap._id; FlashcardStudySession.set_id -> FlashcardSet._id (logic)",
    "userId/student_id/teacher_id/ownerId tham chieu nguoi dung qua Keycloak/Profile (logic)."
  ],
  indexPolicy: [
    "declaredIndexes chep metadata annotation Java, KHONG phai danh sach indexes da tao tren MongoDB.",
    "MongoIndexInitializer.java chi tao 9 index khong unique cho RoadMap, NodeProgressTracking, QuizAttempt va Quiz.",
    "Spring Data co the map property Java sang @Field/_id khi resolve index. Snapshot ben duoi ghi key BSON thuc te.",
    "_id_ unique index do MongoDB tu tao cho collection. Khong tu dong tao cac unique indexes tu file nay.",
    "@NotBlank/@Size la validation Java, khong dong nghia MongoDB co schema validator."
  ],
  publishedRoadmapFlow: [
    "Teacher edits -> Hocuspocus/Yjs -> Redis Stream -> RoadmapDraft (mutable snapshot).",
    "Publish request -> durable checkpoint -> atomic replacement of RoadmapPublishedCurrent + compact RoadmapPublishEvent.",
    "ClassRoadmapAllocation references roadmapId; learners read the current Published document.",
    "Allocation-scoped placements and redo requirements are stored separately from shared Published content.",
    "Learning evidence remains immutable; roadmapVersionId is retained only when present on legacy records."
  ]
};

// Snapshot metadata thuc te, KHONG chua noi dung document hay thong tin nguoi dung.
const liveSnapshot = {
  capturedOn: "2026-10-21",
  database: "roadmap-db",
  collections: {
    RoadMap: { count: 2, options: {}, indexes: [
      idx("_id_", { _id: 1 }),
      idx("idx_roadmap_permission_user", { "permissions.userId": 1, is_deleted: 1 }),
      idx("idx_roadmap_node", { "nodes.nodeId": 1, is_deleted: 1 }),
      idx("idx_roadmap_owner", { ownerId: 1, is_deleted: 1 }),
      idx("idx_roadmap_scope", { scope: 1, is_deleted: 1 })
    ] },
    RoadMapCategory: { count: 1, options: {}, indexes: [idx("_id_", { _id: 1 })] },
    NodeProgressTracking: { count: 2, options: {}, indexes: [
      idx("_id_", { _id: 1 }), idx("idx_node_progress_user_roadmap", { userId: 1, roadmapId: 1 })
    ] },
    Quiz: { count: 2, options: {}, indexes: [
      idx("_id_", { _id: 1 }), idx("idx_quiz_teacher", { teacher_id: 1, deleted: 1, created_at: -1 }),
      idx("idx_quiz_roadmap", { roadmap_id: 1, visible: 1, deleted: 1 }),
      idx("idx_quiz_node", { node_id: 1, visible: 1, deleted: 1 })
    ] },
    Question: { count: 2, options: {}, indexes: [idx("_id_", { _id: 1 })] },
    QuizAttempt: { count: 0, options: {}, indexes: [
      idx("_id_", { _id: 1 }), idx("idx_attempt_quizid_student", { "quiz._id": 1, student_id: 1, deleted: 1 })
    ] },
    FlashcardSet: { count: 1, options: {}, indexes: [idx("_id_", { _id: 1 })] }
  }
};

database.liveSnapshot = liveSnapshot;
if (typeof module !== "undefined") module.exports = database;

// Node CLI. --summary chi in danh sach collection; bo flag de xem toan bo fields.
if (typeof require !== "undefined" && require.main === module) {
  console.log(`${database.name} | ${database.engine} | ${database.container}`);
  console.table(Object.entries(database.collections).map(([name, definition]) => ({
    collection: name,
    fields: Object.keys(definition.fields).length,
    inSnapshot: Object.hasOwn(liveSnapshot.collections, name),
    documents: liveSnapshot.collections[name]?.count ?? 0,
    declaredIndexes: definition.declaredIndexes.length,
    liveIndexes: liveSnapshot.collections[name]?.indexes.length ?? 0
  })));
  if (!process.argv.includes("--summary")) {
    console.log("\nEnums:", database.enums);
    for (const [name, definition] of Object.entries(database.collections)) {
      console.log(`\n=== ${name} (${definition.source}) ===`);
      console.table(Object.entries(definition.fields).map(([field, type]) => ({ field, type })));
      console.log("Annotation indexes:", JSON.stringify(definition.declaredIndexes, null, 2));
      console.log("Live indexes:", JSON.stringify(liveSnapshot.collections[name]?.indexes ?? [], null, 2));
      definition.notes.forEach(note => console.log("Note:", note));
    }
    for (const [name, fields] of Object.entries(database.embedded)) {
      console.log(`\n=== Embedded: ${name} ===`);
      console.table(Object.entries(fields).map(([field, type]) => ({ field, type })));
    }
    console.log("\nRelationships:", database.relationships);
    console.log("\nIndex policy:", database.indexPolicy);
  }
}

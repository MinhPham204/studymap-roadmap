if (typeof db === "undefined") {
  throw new Error(
    'This seed file must be run with mongosh, not node. Example: mongosh "<connection-string>" docs/roadmap-category-seed.mongodb.js'
  );
}

const now = new Date();

db.getCollection("RoadMapCategory").deleteMany({
  _id: {
    $in: [
      "cat-1",
      "cat-backend",
      "cat-frontend",
      "cat-devops",
      "cat-data",
      "cat-mobile"
    ]
  }
});

db.getCollection("RoadMapCategory").insertMany([
  {
    _id: "cat-1",
    name: "IT",
    description: "General information technology roadmap category.",
    created_date: now,
    updated_date: now,
    is_deleted: false
  },
  {
    _id: "cat-backend",
    name: "Backend",
    description: "Roadmaps for backend engineering, APIs, databases, and distributed systems.",
    created_date: now,
    updated_date: now,
    is_deleted: false
  },
  {
    _id: "cat-frontend",
    name: "Frontend",
    description: "Roadmaps for web UI engineering, accessibility, performance, and design systems.",
    created_date: now,
    updated_date: now,
    is_deleted: false
  },
  {
    _id: "cat-devops",
    name: "DevOps",
    description: "Roadmaps for CI/CD, infrastructure, observability, and deployment operations.",
    created_date: now,
    updated_date: now,
    is_deleted: false
  },
  {
    _id: "cat-data",
    name: "Data Engineering",
    description: "Roadmaps for data pipelines, warehousing, analytics, and processing platforms.",
    created_date: now,
    updated_date: now,
    is_deleted: false
  },
  {
    _id: "cat-mobile",
    name: "Mobile",
    description: "Roadmaps for Android, iOS, cross-platform development, and mobile architecture.",
    created_date: now,
    updated_date: now,
    is_deleted: false
  }
]);
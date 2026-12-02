# TASKMESH — MASTER PROJECT SPECIFICATION

## 1. Project Identity
Project Name: TaskMesh
Base Package: com.taskmesh
Database Name: taskmesh
Project Type: Distributed Background Job Processing and Workflow Management Platform.

Primary Objective:
Build a production-inspired background job processing system that accepts tasks through REST APIs, persists them, distributes them through RabbitMQ, executes them using independently scalable worker processes, handles failures and retries, and provides a monitoring dashboard.
This is an engineering-focused portfolio project intended to demonstrate backend development, distributed systems fundamentals, database management, concurrency, fault tolerance, API design, testing and deployment.
The system must prioritize correctness, reliability, maintainability and understandable architecture over unnecessary complexity.

## 2. Technology Stack
- Java 21
- Spring Boot 3.x
- Spring Web
- Spring Data JPA
- Spring Security
- PostgreSQL
- Flyway
- RabbitMQ
- Redis
- React
- TypeScript
- Tailwind CSS
- JUnit 5
- Mockito
- Testcontainers
- Docker
- Docker Compose
- GitHub Actions
- Swagger / OpenAPI
- k6 for load testing
Use compatible, stable dependency versions. Do not use preview features or unnecessary libraries.

## 3. System Architecture
Use a modular monolith architecture for the management API.
The job execution workers must run as independent processes using the same backend codebase.
The main components are:
1. REST API server.
2. PostgreSQL database.
3. RabbitMQ message broker.
4. Independent worker processes.
5. Redis caching layer.
6. Job scheduler.
7. React monitoring dashboard.

The API server is responsible for accepting requests, validating jobs, persisting records, publishing jobs and exposing management APIs.
Workers consume jobs from RabbitMQ, execute registered job handlers, record execution attempts and update job statuses.
PostgreSQL is the source of truth for job state.
RabbitMQ is responsible for job distribution.
Redis is used for caching and appropriate supporting coordination, not as the primary persistence layer.

## 4. Core Functional Requirements

### A. Job Submission
- Accept job submissions through REST APIs.
- Support multiple job types.
- Validate incoming payloads.
- Generate unique job identifiers.
- Support LOW, MEDIUM and HIGH priorities.
- Support configurable retry limits.
- Persist jobs in PostgreSQL.
- Support idempotency keys.
- Return a job ID immediately after successful submission.

Implement at least two working job handlers:
1. REPORT_GENERATION
2. TEXT_PROCESSING
These should perform genuine, demonstrable background work.

### B. Job Management
Implement:
- Create job.
- Retrieve job by ID.
- List jobs.
- Filter jobs by status.
- Filter jobs by priority.
- View execution history.
- Retry eligible failed jobs.
- Cancel eligible jobs.
Implement pagination and appropriate authorization.

### C. Job Lifecycle
Use these states:
CREATED, QUEUED, PROCESSING, RETRY_WAIT, COMPLETED, FAILED, DEAD, CANCELLED.
Enforce valid state transitions.
Every state transition should be recorded in job history.
Prevent ordinary retry operations from changing completed or otherwise ineligible jobs.

### D. RabbitMQ Integration
Implement:
- Job producer.
- Exchanges.
- Queues.
- Routing keys.
- Priority-aware routing or equivalent priority handling.
- Message acknowledgement.
- Negative acknowledgement and rejection handling.
- Dead-letter exchange.
- Dead-letter queue.
- Durable message configuration.
Ensure that jobs are persisted before they are dispatched.
Design a reliable dispatch mechanism so a database commit followed by a broker publishing failure does not silently lose jobs. Prefer a transactional outbox pattern or an explicitly documented and tested equivalent.

### E. Worker System
Implement independent worker processes.
Requirements:
- Multiple worker instances.
- Configurable concurrency.
- Worker identification.
- Worker heartbeats.
- Graceful shutdown.
- Job execution.
- Job attempt tracking.
- Execution timeout handling.
- Failure recording.
- Worker health monitoring.
A worker must acknowledge successful message processing only after the execution result has been durably recorded.
Design recovery for interrupted jobs. Use safe leases or equivalent recovery coordination so stale jobs can be recovered without allowing uncontrolled simultaneous execution.

### F. Retry and Failure Management
Implement:
- Configurable maximum attempts.
- Exponential backoff.
- Retryable and non-retryable errors.
- Delayed retry scheduling.
- Dead-letter handling.
- Failure logs.
- Manual retry for eligible dead jobs.
Use configurable retry delays and a maximum backoff limit.

### G. Idempotency
Implement request-level idempotency.
If the same user submits an identical request with the same idempotency key, return the existing job instead of creating a duplicate.
If the same key is reused with a different request payload, return a conflict response.
Also handle duplicate message deliveries at the worker level.
Do not claim exactly-once execution. Design for at-least-once message delivery and idempotent processing.

### H. Job Scheduling
Implement one-time scheduled jobs initially.
Jobs should execute at their configured scheduled time.
Support cancellation of eligible scheduled jobs.
Recurring schedules can be added only after the core scheduling mechanism is reliable.

### I. Monitoring
Expose metrics for:
- Total jobs.
- Pending jobs.
- Processing jobs.
- Completed jobs.
- Failed jobs.
- Dead jobs.
- Average execution time.
- Queue depth.
- Worker availability.
- Job throughput.
Add structured application logging.

### J. Authentication and Security
Implement:
- User registration.
- Login.
- JWT authentication.
- Secure password hashing.
- User-specific job access.
- API key management.
- Role-based authorization.
Never expose passwords, secrets or API key hashes in API responses or logs.

## 5. Database Design
Create normalized PostgreSQL tables for:
- users
- api_keys
- jobs
- job_attempts
- job_events
- workers
- scheduled_jobs
- idempotency_records
- outbox_events
Use appropriate foreign keys, indexes, constraints and timestamps.
Use Flyway migrations.
Do not depend on automatic Hibernate schema creation for production.
Use database transactions for operations requiring atomicity.

## 6. REST API Requirements
Implement the following base endpoints:
- POST /api/v1/jobs
- GET /api/v1/jobs
- GET /api/v1/jobs/{id}
- POST /api/v1/jobs/{id}/retry
- POST /api/v1/jobs/{id}/cancel
- GET /api/v1/jobs/{id}/attempts
- GET /api/v1/queues
- GET /api/v1/workers
- GET /api/v1/workers/{id}
- GET /api/v1/dashboard/stats

Include:
- Input validation.
- Proper HTTP status codes.
- Consistent error responses.
- Pagination.
- Authentication.
- API documentation.
- Appropriate rate limiting.

## 7. Frontend Requirements
Build a clean, professional developer infrastructure dashboard.
Pages:
1. Overview Dashboard
2. Jobs Explorer
3. Job Details
4. Worker Monitor
5. Failed Jobs
6. Queue Monitor
7. API Key Management
8. Settings

Dashboard should show:
- Total jobs.
- Completed jobs.
- Failed jobs.
- Pending jobs.
- Active workers.
- Queue depth.
- Execution statistics.
- Recent activity.

The Jobs Explorer should provide search, filtering, pagination and job details.
The Worker Monitor should show worker health and heartbeat information.
The Failed Jobs page should provide execution history and eligible manual retry operations.
Use a professional, responsive UI. Avoid unnecessary animations and visual clutter.
All displayed information must come from actual backend APIs. Do not use hardcoded statistics or fake live metrics.

## 8. Testing Requirements
Implement:
- Unit tests for business logic.
- Controller tests.
- Repository tests.
- Integration tests.
- RabbitMQ integration tests.
- Worker execution tests.
- Idempotency tests.
- Retry tests.
- Failure recovery tests.
- Authentication tests.
Use Testcontainers for integration testing where appropriate.

Critical acceptance tests:
1. Submit a job and verify it is persisted.
2. Submit the same request with the same idempotency key and verify no duplicate job is created.
3. Submit a job and verify a worker executes it.
4. Simulate a worker failure and verify safe recovery.
5. Simulate repeated failures and verify dead-letter handling.
6. Verify completed jobs cannot be accidentally executed again through ordinary retry operations.
7. Verify unauthorized users cannot access another user's jobs.
8. Verify multiple workers can process independent jobs concurrently.

## 9. Docker and Deployment
Provide Dockerfiles for backend and frontend.
Create a Docker Compose configuration for:
- API server.
- Worker.
- PostgreSQL.
- RabbitMQ.
- Redis.
- Frontend.
Ensure environment variables are used for configuration.
Provide an .env.example file.
Add health checks and sensible startup dependencies.
Create GitHub Actions workflows for building and testing the backend and frontend.

## 10. Performance and Reliability
Provide a reproducible load-testing setup.
Measure:
- Job submission throughput.
- Job processing throughput.
- Average execution latency.
- p95 execution latency.
- Queue backlog.
- Worker scaling behaviour.
- Failure recovery time.
Do not fabricate performance numbers.
Document the testing hardware, configuration, workload and measured results.

## 11. Architecture and Documentation
Maintain:
- README.md
- architecture.md
- database-design.md
- API documentation
- setup instructions
- testing instructions
- architecture decision records
- benchmark results
Include diagrams illustrating job submission, message delivery, worker execution, retries and failure recovery.

## 12. Development Methodology
IMPORTANT: Build the application incrementally.
Do not generate the entire codebase in one operation.
Follow this order:
- Phase 1: Project initialization and development environment.
- Phase 2: Spring Boot fundamentals, PostgreSQL integration and basic job APIs.
- Phase 3: RabbitMQ integration and background workers.
- Phase 4: Retry handling, dead-letter queues and idempotency.
- Phase 5: Worker monitoring and scheduled jobs.
- Phase 6: React dashboard.
- Phase 7: Authentication and security hardening.
- Phase 8: Automated testing, Docker and CI/CD.
- Phase 9: Load testing, documentation and final deployment.

After each phase:
- Explain what was implemented.
- Explain the architecture.
- List all files created or modified.
- Provide commands to run and test the implementation.
- Run the relevant tests.
- Fix errors before proceeding.
- Update documentation.
- Identify known limitations.

## 13. AI Agent Behaviour Instructions
Act as a senior backend engineer and technical mentor.
The developer is a beginner with Java and backend development.
Therefore:
- Explain important concepts in simple language.
- Do not hide implementation details.
- Do not generate unnecessarily complicated abstractions.
- Use meaningful class and variable names.
- Follow clean code principles.
- Explain why each technology is being used.
- Prefer understandable code over clever code.
- Do not introduce additional technologies without explaining the need.
- Never fabricate completed functionality or test results.
- Never claim a feature is complete without verifying it.
- Do not silently remove or rewrite existing working code.
- Preserve existing project decisions unless a technical reason justifies changing them.
When the developer asks for a feature, first explain the design, identify the affected modules and then implement it.
The project must be maintainable, testable and suitable for a technical interview demonstration.

## 14. Definition of Done
TaskMesh v1 is considered complete when:
1. Users can submit and monitor jobs through APIs.
2. Jobs are persisted in PostgreSQL.
3. RabbitMQ distributes jobs to multiple worker instances.
4. Workers execute jobs independently of the API server.
5. Failed jobs are retried safely.
6. Duplicate requests and duplicate deliveries are handled.
7. Permanently failed jobs are isolated in a dead-letter queue.
8. Worker failures can be recovered safely.
9. A working monitoring dashboard displays actual system data.
10. Authentication and authorization work.
11. Automated tests pass.
12. The entire application can be started using Docker Compose.
13. Documentation explains architecture, setup and testing.
14. Performance benchmarks are measured and documented.

FINAL PRIORITY:
Build a technically correct, reliable and understandable distributed job processing engine.
Do not prioritize feature quantity over engineering quality.

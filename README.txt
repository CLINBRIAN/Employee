# Redis Architecture – Employee API

## 1. Architecture
The Employee API uses Redis 7 for caching and distributed locking.
Redis runs as a Docker service and is protected by password authentication.
The API and Redis Exporter communicate with Redis through the internal Docker network (`redis-network`).
A separate localhost-only network connection allows local integration tests running outside Docker to access Redis.
## 2. Caching Strategy
Three Redis caches are configured:
- `departments`: caches individual department records.
- `department-lists`: caches department lists.
- `missing-departments`: caches department lookup misses to reduce repeated database queries.
Cache entries use a 10-minute TTL with random jitter of up to 120 seconds. Negative-cache entries use a 30-second TTL.
Department changes trigger cache invalidation after successful transaction commits.
## 3. Distributed Locking
Redis distributed locks protect department operations against concurrent modifications.
The implementation uses:
- Unique UUID tokens.
- Redis SET NX EX for lock acquisition.
- A 30-second lock lease.
- A 5-second acquisition timeout.
- Retry intervals of 50 milliseconds.
- Lua scripts for token-verified lock release and renewal.
- Automatic renewal every 10 seconds.
- An `AtomicBoolean` to track lock loss.
Operations abort when lock ownership is lost.
## 4. Failure Behaviour
The application follows a fail-closed approach for Redis-dependent department operations.
If Redis is unavailable or a required lock cannot be acquired, the operation fails rather than proceeding without the lock.
This prioritizes consistency over availability.
Redis recovery allows operations to resume once connectivity is restored.
## 5. Monitoring and Observability
Redis monitoring is supported through:
- Spring Boot Actuator health checks and metrics.
- Prometheus.
- Grafana.
- Redis Exporter.
Redis health is exposed through the application's health endpoint.
## 6. Trade-offs and Limitations
- Redis introduces an additional infrastructure dependency.
- Redis outages affect operations that require distributed locks.
- Cache invalidation must be coordinated with successful database transactions.
- Lease-based Redis locks alone do not guarantee strict linearizability in every failure scenario. Fencing tokens or stronger coordination may be required for stronger guarantees.
## 7. Verification
The implementation was verified through unit tests, integration tests, concurrency tests, lock-renewal tests and Redis outage/recovery tests
The complete Maven verification suite passed: 112 tests, zero failures and zero errors.

production deployment verified

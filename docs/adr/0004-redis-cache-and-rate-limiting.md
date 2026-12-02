# ADR 0004: Redis Fixed-Window Rate Limiting and Short-TTL Dashboard Caching

## Status
Accepted

## Context
Two hot-path concerns affect API stability:
1. Dashboard polling (`GET /api/v1/dashboard/stats`) aggregates counts and latency percentiles over `jobs` and `workers`, which becomes expensive under concurrent browser tabs.
2. Unauthenticated or runaway API callers can flood `POST /api/v1/jobs`.

## Decision
Use **Redis 7** for two lightweight, bounded responsibilities:
1. **API Rate Limiting (`RateLimitFilter`)**: Per-minute fixed-window counter (`taskmesh:ratelimit:{subject}:{epochMinute}`) using Redis `INCR` + `EXPIRE(65s)` keyed by authenticated `user:{userId}` (or `ip:{remoteAddr}` for anonymous routes). Returns `429 Too Many Requests` with `X-RateLimit-Limit` and `X-RateLimit-Remaining` headers. Falls back cleanly to a local `ConcurrentHashMap` if Redis is unreachable so temporary cache downtime never takes down the API.
2. **Dashboard Stats Caching (`DashboardStatsService`)**: Caches aggregated overview statistics for `5s` (`taskmesh.dashboard.cache-ttl-seconds: 5`), scoped appropriately per authenticated principal.

## Consequences
- **Positive**: Sub-millisecond rate-limit checks shared consistently across API instances, and ~90%+ reduction in repeated dashboard aggregation SQL queries without stale-data risk beyond 5s.
- **Trade-off**: Fixed-window buckets allow small boundary bursts (up to 2x across a minute boundary); sliding-window Lua scripts can drop in later if strict smoothing is needed.

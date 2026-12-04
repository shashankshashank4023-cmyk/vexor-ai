package com.vexor.api.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Distributed per-repository Token Bucket rate limiter.
 * Uses an atomic Redis Lua script across replicas and falls back gracefully
 * to local Bucket4j buckets when Redis is unavailable.
 */
@Component
public class Bucket4jRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(Bucket4jRateLimiter.class);
    private static final String KEY_PREFIX = "vexor:ratelimit:webhook:";

    private static final String TOKEN_BUCKET_LUA = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refill_per_min = tonumber(ARGV[2])
            local now_ms = tonumber(ARGV[3])

            local data = redis.call('HMGET', key, 'tokens', 'last_refill_ms')
            local tokens = tonumber(data[1])
            local last_refill_ms = tonumber(data[2])

            if tokens == nil then
                tokens = capacity
                last_refill_ms = now_ms
            else
                local elapsed = math.max(0, now_ms - last_refill_ms)
                local refill = (elapsed / 60000.0) * refill_per_min
                tokens = math.min(capacity, tokens + refill)
                last_refill_ms = now_ms
            end

            local allowed = 0
            if tokens >= 1.0 then
                tokens = tokens - 1.0
                allowed = 1
            end

            redis.call('HMSET', key, 'tokens', tostring(tokens), 'last_refill_ms', tostring(last_refill_ms))
            redis.call('PEXPIRE', key, 120000)
            return allowed
            """;

    private final ConcurrentHashMap<String, Bucket> localBuckets = new ConcurrentHashMap<>();
    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> luaScript = new DefaultRedisScript<>(TOKEN_BUCKET_LUA, Long.class);

    public Bucket4jRateLimiter() {
        this.redisTemplate = null;
    }

    @Autowired
    public Bucket4jRateLimiter(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplate = redisTemplateProvider.getIfAvailable();
    }

    public void consumeOrThrow(String repoFullName, int rpmLimit) {
        int capacity = Math.max(1, rpmLimit);
        if (redisTemplate != null) {
            try {
                Long allowed = redisTemplate.execute(
                        luaScript,
                        List.of(KEY_PREFIX + repoFullName),
                        String.valueOf(capacity),
                        String.valueOf(capacity),
                        String.valueOf(System.currentTimeMillis())
                );
                if (allowed != null) {
                    if (allowed == 0L) {
                        throw new RateLimitExceededException(repoFullName, 60L / capacity);
                    }
                    return;
                }
            } catch (RateLimitExceededException ex) {
                throw ex;
            } catch (Exception ex) {
                log.debug("Redis rate-limiter unavailable, falling back to local Bucket4j: {}", ex.getMessage());
            }
        }

        Bucket bucket = localBuckets.computeIfAbsent(repoFullName + ":" + capacity, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(capacity)
                                .refillGreedy(capacity, Duration.ofMinutes(1))
                                .build())
                        .build()
        );
        if (!bucket.tryConsume(1)) {
            throw new RateLimitExceededException(repoFullName, 60L / capacity);
        }
    }

    public static class RateLimitExceededException extends RuntimeException {
        private final long retryAfterSeconds;

        public RateLimitExceededException(String repoFullName, long retryAfterSeconds) {
            super("Rate limit exhausted for repository: " + repoFullName);
            this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
        }

        public long getRetryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}

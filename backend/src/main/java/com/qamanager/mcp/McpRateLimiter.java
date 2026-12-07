package com.qamanager.mcp;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis 고정 창(fixed window) 속도 제한. 키는 고정 접두사 + 코드가 정한 bucket + 해석된 클라이언트 IP 뿐이라
 * 요청자가 키 모양을 고를 수 없다.
 */
@Component
public class McpRateLimiter {

    private static final String PREFIX = "mcp:rate:";

    private final StringRedisTemplate redis;

    public McpRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 창 안에서 limit 번째 요청까지 true. INCR 후 최초 1회만 EXPIRE 를 건다. */
    public boolean tryAcquire(String bucket, String ip, int limit, Duration window) {
        String key = PREFIX + bucket + ":" + ip;
        Long count = redis.opsForValue().increment(key);
        if (count == null) {
            return false;
        }
        if (count == 1L) {
            redis.expire(key, window);
        } else if (count > limit && redis.getExpire(key) == -1L) {
            // INCR 직후 EXPIRE 가 실패해 만료 없이 남은 카운터가 영구 차단이 되지 않도록 복구한다.
            redis.expire(key, window);
        }
        return count <= limit;
    }
}

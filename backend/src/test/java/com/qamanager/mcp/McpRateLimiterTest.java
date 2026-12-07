package com.qamanager.mcp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class McpRateLimiterTest {

    private final Map<String, Long> backing = new HashMap<>();
    private StringRedisTemplate redis;
    private McpRateLimiter limiter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment(anyString())).thenAnswer(inv -> backing.merge(inv.getArgument(0), 1L, Long::sum));
        when(redis.expire(anyString(), org.mockito.ArgumentMatchers.any(Duration.class))).thenReturn(true);
        when(redis.getExpire(anyString())).thenReturn(60L);
        limiter = new McpRateLimiter(redis);
    }

    @Test
    void 창_안에서_한도까지만_허용한다() {
        Duration window = Duration.ofMinutes(1);
        assertThat(limiter.tryAcquire("register", "1.2.3.4", 3, window)).isTrue();
        assertThat(limiter.tryAcquire("register", "1.2.3.4", 3, window)).isTrue();
        assertThat(limiter.tryAcquire("register", "1.2.3.4", 3, window)).isTrue();
        assertThat(limiter.tryAcquire("register", "1.2.3.4", 3, window)).isFalse();

        // 만료는 첫 INCR 때 한 번만 건다
        verify(redis, times(1)).expire("mcp:rate:register:1.2.3.4", window);
        // 다른 IP 는 별도 카운터
        assertThat(limiter.tryAcquire("register", "5.6.7.8", 3, window)).isTrue();
    }

    @Test
    void IPv6_는_64비트_접두사_단위로_세고_IPv4_는_주소_그대로_센다() {
        Duration window = Duration.ofMinutes(1);
        assertThat(limiter.tryAcquire("register", "2001:db8:1:2:0:0:0:1", 2, window)).isTrue();
        assertThat(limiter.tryAcquire("register", "2001:db8:1:2:ffff:abcd:0:9", 2, window)).isTrue();
        assertThat(limiter.tryAcquire("register", "2001:0db8:0001:0002::42", 2, window))
                .as("같은 /64 의 다른 주소는 같은 카운터").isFalse();
        assertThat(limiter.tryAcquire("register", "2001:db8:1:3::1", 2, window)).as("다른 /64").isTrue();
        assertThat(backing).containsKeys("mcp:rate:register:2001:db8:1:2::/64", "mcp:rate:register:2001:db8:1:3::/64");

        assertThat(limiter.tryAcquire("register", "10.0.0.1", 1, window)).isTrue();
        assertThat(limiter.tryAcquire("register", "10.0.0.2", 1, window)).as("IPv4 는 주소마다 따로").isTrue();
        assertThat(backing).containsKeys("mcp:rate:register:10.0.0.1", "mcp:rate:register:10.0.0.2");
    }

    @Test
    void 만료가_빠진_카운터는_한도를_넘을_때_다시_만료를_건다() {
        when(redis.getExpire(anyString())).thenReturn(-1L);
        Duration window = Duration.ofMinutes(1);
        limiter.tryAcquire("register", "1.2.3.4", 1, window);
        assertThat(limiter.tryAcquire("register", "1.2.3.4", 1, window)).isFalse();
        verify(redis, times(2)).expire("mcp:rate:register:1.2.3.4", window);
    }
}

package com.qamanager.mcp.oauth;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 맵으로 흉내 낸 StringRedisTemplate (set / get / getAndDelete 만). */
final class FakeRedis {

    final Map<String, String> backing = new HashMap<>();
    final Map<String, Duration> ttls = new HashMap<>();
    final StringRedisTemplate template;

    @SuppressWarnings("unchecked")
    FakeRedis() {
        template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(ops);
        doAnswer(inv -> {
            backing.put(inv.getArgument(0), inv.getArgument(1));
            ttls.put(inv.getArgument(0), inv.getArgument(2));
            return null;
        }).when(ops).set(anyString(), anyString(), any(Duration.class));
        when(ops.get(anyString())).thenAnswer(inv -> backing.get(inv.<String>getArgument(0)));
        when(ops.getAndDelete(anyString())).thenAnswer(inv -> backing.remove(inv.<String>getArgument(0)));
    }
}

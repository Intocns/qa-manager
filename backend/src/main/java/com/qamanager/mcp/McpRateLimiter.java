package com.qamanager.mcp;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Duration;

/**
 * Redis 고정 창(fixed window) 속도 제한. 키는 고정 접두사 + 코드가 정한 bucket + 해석된 클라이언트 IP 뿐이라
 * 요청자가 키 모양을 고를 수 없다. IPv6 는 주소 하나가 아니라 /64 단위로 센다(한 회선이 /64 를 통째로 받는 경우가
 * 흔해 주소를 바꿔 가며 한도를 피할 수 있다). IPv4 는 주소 그대로.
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
        String key = PREFIX + bucket + ":" + clientKey(ip);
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

    /** IPv6 면 앞 64비트("2001:db8:1:2::/64"), 그 밖(IPv4·해석 불가)은 그대로. DNS 조회는 하지 않는다. */
    static String clientKey(String ip) {
        if (ip == null || ip.indexOf(':') < 0) {
            return ip;
        }
        InetAddress address;
        try {
            address = InetAddress.ofLiteral(ip);
        } catch (IllegalArgumentException e) {
            return ip;
        }
        if (!(address instanceof Inet6Address)) {
            return address.getHostAddress(); // ::ffff:1.2.3.4 같은 IPv4 매핑 주소
        }
        byte[] b = address.getAddress();
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < 8; i += 2) {
            prefix.append(Integer.toHexString(((b[i] & 0xff) << 8) | (b[i + 1] & 0xff))).append(':');
        }
        return prefix.append(":/64").toString();
    }
}

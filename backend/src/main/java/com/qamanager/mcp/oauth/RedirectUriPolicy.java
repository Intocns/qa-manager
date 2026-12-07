package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * OAuth redirect_uri 허용 규칙.
 *
 * - 등록 가능: 허용 호스트(app.mcp.allowed-redirect-hosts)의 https(기본 포트만), 또는 loopback http(localhost, 127.0.0.1, 포트 무관).
 *   서브도메인·userinfo·fragment·비표준 포트·파싱 불가 주소는 거부한다.
 * - 인가 요청: 등록값과 문자열이 완전히 같아야 한다. loopback 만 포트 차이를 허용한다(RFC 8252 §7.3).
 *   허용 호스트 설정에서 빠진 호스트는 이미 등록됐어도 더는 일치하지 않는다.
 */
@Component
public class RedirectUriPolicy {

    private static final int MAX_LENGTH = 2000;
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1");

    private final Set<String> allowedHosts;

    public RedirectUriPolicy(McpProperties properties) {
        List<String> hosts = properties.allowedRedirectHosts() == null ? List.of() : properties.allowedRedirectHosts();
        this.allowedHosts = hosts.stream()
                .filter(Objects::nonNull)
                .map(h -> h.trim().toLowerCase(Locale.ROOT))
                .filter(h -> !h.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isRegistrable(String uri) {
        return parse(uri) != null;
    }

    public boolean matches(List<String> registered, String requested) {
        URI req = parse(requested);
        if (req == null || registered == null) {
            return false;
        }
        for (String candidate : registered) {
            if (requested.equals(candidate)) {
                return true;
            }
            if (isLoopback(req)) {
                URI reg = parse(candidate);
                if (reg != null && isLoopback(reg) && withoutPort(reg).equals(withoutPort(req))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 규칙을 통과하면 파싱된 URI, 아니면 null. */
    private URI parse(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_LENGTH) {
            return null;
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            return null;
        }
        // 절대 주소이고 서버 기반 authority(host)가 있어야 한다. javascript:, https:host 같은 불투명 URI 는 host 가 null.
        if (uri.isOpaque() || uri.getScheme() == null || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            return null;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (scheme.equals("https")) {
            boolean defaultPort = uri.getPort() == -1 || uri.getPort() == 443;
            return defaultPort && allowedHosts.contains(host) ? uri : null;
        }
        if (scheme.equals("http")) {
            return LOOPBACK_HOSTS.contains(host) ? uri : null;
        }
        return null;
    }

    private static boolean isLoopback(URI uri) {
        return uri.getScheme().equalsIgnoreCase("http");
    }

    /** 포트만 뺀 주소. scheme·host 는 원문 그대로 비교한다(대소문자 차이도 다른 주소로 본다). */
    private static String withoutPort(URI uri) {
        return uri.getScheme() + "://" + uri.getHost()
                + (uri.getRawPath() == null ? "" : uri.getRawPath())
                + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
    }
}

package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * OAuth redirect_uri 허용 규칙.
 *
 * - 허용 목록(app.mcp.allowed-redirect-hosts)의 항목은 두 가지다.
 *   {@code host} — 그 호스트의 https 주소는 경로 무관. {@code host/path} — 그 호스트·그 경로(원문 그대로 완전 일치)의
 *   https 주소만, 쿼리 없이. 기본값은 Claude 콜백 주소 두 개(claude.ai·claude.com 의 /api/mcp/auth_callback).
 * - 등록 가능: 위 허용 목록의 https(기본 포트만), 또는 loopback http(localhost, 127.0.0.1, 포트 무관).
 *   서브도메인·userinfo·fragment·비표준 포트·ASCII 가 아닌 문자·파싱 불가 주소는 거부한다.
 *   쿼리에 code·state·error·error_description 이 이미 있으면 응답 파라미터와 섞이므로 거부한다.
 * - 인가 요청: 등록값과 문자열이 완전히 같아야 한다. loopback 만 포트 차이를 허용한다(RFC 8252 §7.3).
 *   같은 규칙을 다시 적용하므로 허용 목록에서 빠진 주소는 이미 등록됐어도 더는 일치하지 않는다.
 */
@Component
public class RedirectUriPolicy {

    private static final int MAX_LENGTH = 2000;
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1");
    /** 인가 응답이 붙이는 파라미터. 등록 주소의 쿼리에 이미 있으면 거부한다. */
    private static final Set<String> RESPONSE_PARAMS = Set.of("code", "state", "error", "error_description");

    /** 경로 무관으로 허용하는 호스트(소문자). */
    private final Set<String> anyPathHosts = new HashSet<>();
    /** host + path 로 정확히 허용하는 주소. "claude.ai/api/mcp/auth_callback" 꼴(호스트만 소문자). */
    private final Set<String> exactHostPaths = new HashSet<>();

    public RedirectUriPolicy(McpProperties properties) {
        List<String> entries = properties.allowedRedirectHosts() == null ? List.of() : properties.allowedRedirectHosts();
        for (String raw : entries) {
            String entry = raw == null ? "" : raw.trim();
            if (entry.isEmpty()) {
                continue;
            }
            int slash = entry.indexOf('/');
            if (slash < 0) {
                anyPathHosts.add(entry.toLowerCase(Locale.ROOT));
            } else {
                exactHostPaths.add(entry.substring(0, slash).toLowerCase(Locale.ROOT) + entry.substring(slash));
            }
        }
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
        // ASCII 만(java.net.URI 는 비ASCII 경로·쿼리를 받아들이지만 리다이렉트 주소를 만들 때 실패한다).
        if (!value.equals(uri.toASCIIString())) {
            return null;
        }
        // 절대 주소이고 서버 기반 authority(host)가 있어야 한다. javascript:, https:host 같은 불투명 URI 는 host 가 null.
        if (uri.isOpaque() || uri.getScheme() == null || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            return null;
        }
        if (hasResponseParam(uri.getRawQuery())) {
            return null;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (scheme.equals("https")) {
            boolean defaultPort = uri.getPort() == -1 || uri.getPort() == 443;
            return defaultPort && isAllowedHttps(host, uri) ? uri : null;
        }
        if (scheme.equals("http")) {
            return LOOPBACK_HOSTS.contains(host) ? uri : null;
        }
        return null;
    }

    /** host 항목이면 경로 무관, host/path 항목이면 원문 경로가 완전히 같고 쿼리가 없어야 한다. */
    private boolean isAllowedHttps(String host, URI uri) {
        if (anyPathHosts.contains(host)) {
            return true;
        }
        String rawPath = uri.getRawPath() == null ? "" : uri.getRawPath();
        return uri.getRawQuery() == null && exactHostPaths.contains(host + rawPath);
    }

    /** 쿼리 파라미터 이름(디코드 후)에 인가 응답 파라미터가 있는지. 디코드할 수 없으면 있는 것으로 본다. */
    private static boolean hasResponseParam(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return false;
        }
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            String rawName = eq < 0 ? pair : pair.substring(0, eq);
            try {
                if (RESPONSE_PARAMS.contains(URLDecoder.decode(rawName, StandardCharsets.UTF_8))) {
                    return true;
                }
            } catch (IllegalArgumentException e) {
                return true;
            }
        }
        return false;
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

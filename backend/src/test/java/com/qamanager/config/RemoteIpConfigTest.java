package com.qamanager.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.PropertyPlaceholderHelper;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * application.yml 의 신뢰 프록시 정규식(server.tomcat.remoteip.internal-proxies)이
 * YAML 이스케이프와 ${...:default} 플레이스홀더를 거친 뒤에도 의도한 대역만 매칭하는지 고정한다.
 * 이 값이 넓어지면(예: 192.168/16) 그 대역의 클라이언트가 X-Forwarded-For 를 위조해 OTP 를 우회할 수 있다.
 */
class RemoteIpConfigTest {

    private static String resolvedInternalProxies() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
        String raw = (String) sources.get(0).getProperty("server.tomcat.remoteip.internal-proxies");
        assertThat(raw).isNotNull();
        // 환경변수 SECURITY_TRUSTED_PROXIES 미설정 → 기본값 채택 (Spring 과 같은 구분자 규칙)
        PropertyPlaceholderHelper helper = new PropertyPlaceholderHelper("${", "}", ":", null, true);
        return helper.replacePlaceholders(raw, key -> null);
    }

    @Test
    void 전략은_native_이고_기본_신뢰_프록시는_loopback_과_docker_브리지뿐이다() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
        assertThat(sources.get(0).getProperty("server.forward-headers-strategy")).isEqualTo("native");

        Pattern p = Pattern.compile(resolvedInternalProxies());
        // RemoteIpValve 는 matcher(ip).matches() 로 판정한다
        assertThat(p.matcher("127.0.0.1").matches()).isTrue();
        assertThat(p.matcher("::1").matches()).isTrue();
        assertThat(p.matcher("172.18.0.1").matches()).isTrue();
        assertThat(p.matcher("172.31.255.254").matches()).isTrue();

        assertThat(p.matcher("172.32.0.1").matches()).isFalse();
        assertThat(p.matcher("192.168.1.5").matches()).isFalse();
        assertThat(p.matcher("10.0.0.1").matches()).isFalse();
        assertThat(p.matcher("203.0.113.7").matches()).isFalse();
        assertThat(p.matcher("1172.18.0.1").matches()).isFalse();
    }
}

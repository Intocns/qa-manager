package com.qamanager.mcp.tools;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** MCP SDK 로그는 본문·인자 조각을 담을 수 있어 기본·운영 설정 모두에서 꺼져 있어야 한다. */
class McpLoggingConfigTest {

    private static Properties load(String file) {
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource(file));
        return factory.getObject();
    }

    @Test
    void 기본과_운영_설정_모두_MCP_SDK_로그를_끈다() {
        assertThat(load("application.yml").getProperty("logging.level.io.modelcontextprotocol")).isEqualTo("OFF");
        assertThat(load("application-prod.yml").getProperty("logging.level.io.modelcontextprotocol")).isEqualTo("OFF");
    }
}

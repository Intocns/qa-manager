package com.qamanager.auth.otp;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * 보안 판단(신뢰 IP 매칭)과 감사 로그에 쓸 클라이언트 IP 추출기.
 *
 * X-Forwarded-For 는 여기서 직접 읽지 않는다. 헤더 해석은 Tomcat RemoteIpValve
 * ({@code server.forward-headers-strategy: native} + {@code server.tomcat.remoteip.*})가 담당하며,
 * 신뢰 프록시(internal-proxies)에서 온 요청의 헤더만 인정해 오른쪽부터 벗겨낸 뒤 {@link HttpServletRequest#getRemoteAddr()}
 * 에 실제 클라이언트 주소를 넣어 준다. 신뢰 프록시가 아닌 곳(직접 접속)에서 보낸 X-Forwarded-For 는 무시된다.
 *
 * ⚠️ 이 클래스에서 헤더를 다시 읽어 판단하면 안 된다 — 밸브가 남겨 둔 왼쪽 값들은 클라이언트가 임의로 넣은 것이다.
 */
@Component
public class ClientIpResolver {

    public String resolve(HttpServletRequest req) {
        return req.getRemoteAddr();
    }
}

package com.qamanager.common;

import jakarta.servlet.http.HttpServletRequest;

/** 요청 경로 판정 도우미. 경로로 분기하는 필터는 원본 URI 대신 이 값을 쓴다. */
public final class RequestPaths {

    private RequestPaths() {}

    /**
     * 컨테이너가 디코드·정규화한 경로(servletPath + pathInfo).
     * getRequestURI() 원문은 %6d 같은 퍼센트 인코딩으로 판정을 우회할 수 있다.
     */
    public static String decodedPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
    }
}

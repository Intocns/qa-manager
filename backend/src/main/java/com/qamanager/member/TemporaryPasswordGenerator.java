package com.qamanager.member;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * 임시 비밀번호 생성기 (관리자 초기화 · 초기 관리자 부트스트랩).
 * 영문 대소문자·숫자 12자, 눈으로 옮겨 적을 때 헷갈리는 글자(0/O, 1/l/I)는 뺀다. 약 70비트 엔트로피.
 */
@Component
public class TemporaryPasswordGenerator {

    static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    static final int LENGTH = 12;

    private final SecureRandom random = new SecureRandom();

    public String generate() {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}

package com.qamanager.member;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 활성 관리자(ADMIN)가 한 명도 없으면 부팅 시 관리자 계정을 만든다.
 *
 * 대상 상황:
 *  - 첫 설치 (시드 계정은 V22 마이그레이션이 비활성화하므로 활성 계정이 0명)
 *  - 시드 계정(비밀번호 1234)만 관리자로 쓰던 기존 설치 — V22 이후 관리자가 사라지므로 여기서 복구
 *
 * 비밀번호는 INITIAL_ADMIN_PASSWORD 가 있으면 그 값, 없으면 임시 비밀번호를 만들어 로그에 한 번 출력한다.
 * 어느 쪽이든 임시 비밀번호 상태(passwordResetRequired)로 만들어 최초 로그인에서 변경을 강제한다.
 * INITIAL_ADMIN_USERNAME 이 이미 있는 계정이면: 활성 계정은 ADMIN 으로 승격만, 소프트 삭제된 계정은 복구+승격+임시 비밀번호.
 */
@Component
public class InitialAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InitialAdminBootstrap.class);
    private static final int MIN_PASSWORD_LENGTH = 8;

    private final TeamMemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator temporaryPasswordGenerator;
    private final String username;
    private final String configuredPassword;
    private final String displayName;

    public InitialAdminBootstrap(TeamMemberRepository memberRepository,
                                 PasswordEncoder passwordEncoder,
                                 TemporaryPasswordGenerator temporaryPasswordGenerator,
                                 @Value("${app.initial-admin.username:admin}") String username,
                                 @Value("${app.initial-admin.password:}") String configuredPassword,
                                 @Value("${app.initial-admin.name:관리자}") String displayName) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.temporaryPasswordGenerator = temporaryPasswordGenerator;
        this.username = username == null ? "admin" : username.trim();
        this.configuredPassword = configuredPassword == null ? "" : configuredPassword;
        this.displayName = displayName == null || displayName.isBlank() ? "관리자" : displayName.trim();
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (memberRepository.existsByAccountRoleAndDeletedAtIsNull(AccountRole.ADMIN)) {
            return;
        }
        if (username.isBlank()) {
            throw new IllegalStateException("INITIAL_ADMIN_USERNAME 이 비어 있어 초기 관리자를 만들 수 없습니다.");
        }
        if (!configuredPassword.isEmpty() && configuredPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("INITIAL_ADMIN_PASSWORD 는 " + MIN_PASSWORD_LENGTH + "자 이상이어야 합니다.");
        }

        Optional<TeamMember> existing = memberRepository.findByUsername(username);
        if (existing.isPresent() && existing.get().getDeletedAt() == null) {
            TeamMember m = existing.get();
            m.changeAccountRole(AccountRole.ADMIN);
            log.warn("활성 관리자가 없어 기존 계정 '{}' 을(를) ADMIN 으로 승격했습니다 (비밀번호는 그대로).", username);
            return;
        }

        boolean generated = configuredPassword.isEmpty();
        String password = generated ? temporaryPasswordGenerator.generate() : configuredPassword;
        String hash = passwordEncoder.encode(password);

        TeamMember m;
        if (existing.isPresent()) {
            m = existing.get();
            m.restore();
            m.changeAccountRole(AccountRole.ADMIN);
            m.resetPassword(hash);
            log.warn("활성 관리자가 없어 소프트 삭제된 계정 '{}' 을(를) 복구하고 ADMIN 으로 승격했습니다.", username);
        } else {
            m = new TeamMember(username, hash, displayName, null, null);
            m.changeAccountRole(AccountRole.ADMIN);
            m.resetPassword(hash);
            memberRepository.save(m);
            log.warn("활성 관리자가 없어 초기 관리자 계정 '{}' 을(를) 생성했습니다.", username);
        }

        if (generated) {
            // 1회성 부트스트랩 자격증명. 로그인 즉시 변경이 강제되므로 로그에 남는 값은 그 이후 쓸모가 없다.
            log.warn("┌──────────────────────────────────────────────────────────┐");
            log.warn("│ 초기 관리자 임시 비밀번호: {}   (username: {})", password, username);
            log.warn("│ 최초 로그인 시 비밀번호 변경이 강제됩니다. 이 값은 다시 출력되지 않습니다.");
            log.warn("└──────────────────────────────────────────────────────────┘");
        } else {
            log.warn("초기 관리자 '{}' 의 비밀번호는 INITIAL_ADMIN_PASSWORD 값입니다. 최초 로그인 시 변경이 강제됩니다.", username);
        }
    }
}

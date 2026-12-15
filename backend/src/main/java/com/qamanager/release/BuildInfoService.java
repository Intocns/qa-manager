package com.qamanager.release;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 지금 떠 있는 백엔드의 빌드 정보.
 * deploy.sh 가 BUILD_COMMIT(git 커밋)을 넘기면, 그 커밋으로 처음 뜰 때 build_log 에 한 줄 남긴다.
 * 같은 커밋으로 다시 뜨면(재시작·재배포) 번호는 그대로다. BUILD_COMMIT 이 없으면(로컬 개발) 기록하지 않는다.
 */
@Service
public class BuildInfoService {

    private static final Logger log = LoggerFactory.getLogger(BuildInfoService.class);

    private final BuildLogRepository repository;
    private final String commit;

    public BuildInfoService(BuildLogRepository repository, @Value("${app.build.commit:}") String commit) {
        this.repository = repository;
        this.commit = commit == null ? "" : commit.trim();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void register() {
        if (commit.isEmpty()) return;
        if (repository.findByCommitSha(commit).isPresent()) return;
        try {
            BuildLog saved = repository.save(new BuildLog(commit, LocalDateTime.now()));
            log.info("새 빌드 등록: #{} ({})", saved.getId(), commit);
        } catch (DataIntegrityViolationException e) {
            // 파랑/초록이 같은 커밋으로 동시에 떠서 다른 쪽이 먼저 넣은 경우
        }
    }

    public Optional<BuildDto> current() {
        if (commit.isEmpty()) return Optional.empty();
        return repository.findByCommitSha(commit).map(BuildDto::from);
    }

    public record BuildDto(Long number, String commit, String deployedAt) {
        static BuildDto from(BuildLog b) {
            return new BuildDto(b.getId(), b.getCommitSha(), b.getDeployedAt().toString());
        }
    }
}

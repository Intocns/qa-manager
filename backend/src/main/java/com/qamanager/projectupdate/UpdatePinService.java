package com.qamanager.projectupdate;

import com.qamanager.common.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 업데이트 상단 고정. 고정은 개인 설정이라 업데이트 응답(UpdateDto)에 섞지 않고 따로 조회한다 —
 * 목록 순서는 모두가 공유하므로, 고정을 앞으로 올리는 것은 화면이 한다.
 */
@Service
public class UpdatePinService {

    private final UpdatePinRepository pinRepository;
    private final ProjectUpdateRepository updateRepository;

    public UpdatePinService(UpdatePinRepository pinRepository, ProjectUpdateRepository updateRepository) {
        this.pinRepository = pinRepository;
        this.updateRepository = updateRepository;
    }

    @Transactional(readOnly = true)
    public List<Long> pinnedIds(Long projectId, Long memberId) {
        return pinRepository.findPinnedIds(projectId, memberId);
    }

    /** @return 바뀐 뒤 고정 여부 */
    @Transactional
    public boolean toggle(Long updateId, Long memberId) {
        if (!updateRepository.existsById(updateId)) {
            throw ApiException.notFound("업데이트를 찾을 수 없습니다. id=" + updateId);
        }
        UpdatePin.Key key = new UpdatePin.Key(updateId, memberId);
        if (pinRepository.existsById(key)) {
            pinRepository.deleteById(key);
            return false;
        }
        pinRepository.save(new UpdatePin(updateId, memberId));
        return true;
    }
}

package com.qamanager.projectupdate;

import com.qamanager.common.ApiException;
import com.qamanager.project.ProjectRepository;
import com.qamanager.qa.item.QaItemRepository;
import com.qamanager.qa.shared.QaStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** 업데이트 삭제 — QA 가 함께 지워지므로(FK CASCADE) 미해결 QA 가 있으면 막는다. */
@ExtendWith(MockitoExtension.class)
class ProjectUpdateServiceTest {

    @Mock ProjectUpdateRepository updateRepository;
    @Mock ProjectRepository projectRepository;
    @Mock QaItemRepository qaRepository;
    @InjectMocks ProjectUpdateService service;

    @Test
    @DisplayName("미해결 QA 가 있으면 삭제하지 않는다")
    void delete_blockedByOpenQa() {
        when(updateRepository.existsById(1L)).thenReturn(true);
        when(qaRepository.countByProjectUpdateIdAndStatusNotIn(1L, QaStatus.CLOSED_CODES)).thenReturn(2L);

        assertThatThrownBy(() -> service.delete(1L)).isInstanceOf(ApiException.class).hasMessageContaining("2건");
        verify(updateRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("확인완료 QA 만 있거나 QA 가 없으면 삭제한다")
    void delete_allowedWithoutOpenQa() {
        when(updateRepository.existsById(1L)).thenReturn(true);
        when(qaRepository.countByProjectUpdateIdAndStatusNotIn(1L, QaStatus.CLOSED_CODES)).thenReturn(0L);

        service.delete(1L);

        verify(updateRepository).deleteById(1L);
    }
}

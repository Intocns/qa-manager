package com.qamanager.projectupdate;

import com.qamanager.common.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UpdatePinServiceTest {

    @Mock UpdatePinRepository pinRepository;
    @Mock ProjectUpdateRepository updateRepository;
    @InjectMocks UpdatePinService service;

    @Test
    void 고정하지_않은_업데이트는_내_고정으로_저장한다() {
        when(updateRepository.existsById(5L)).thenReturn(true);
        when(pinRepository.existsById(new UpdatePin.Key(5L, 7L))).thenReturn(false);

        assertThat(service.toggle(5L, 7L)).isTrue();

        ArgumentCaptor<UpdatePin> saved = ArgumentCaptor.forClass(UpdatePin.class);
        verify(pinRepository).save(saved.capture());
        assertThat(saved.getValue().getUpdateId()).isEqualTo(5L);
        assertThat(saved.getValue().getMemberId()).isEqualTo(7L);
    }

    @Test
    void 이미_고정했으면_내_고정만_푼다() {
        when(updateRepository.existsById(5L)).thenReturn(true);
        when(pinRepository.existsById(new UpdatePin.Key(5L, 7L))).thenReturn(true);

        assertThat(service.toggle(5L, 7L)).isFalse();

        verify(pinRepository).deleteById(new UpdatePin.Key(5L, 7L));
        verify(pinRepository, never()).save(any());
    }

    @Test
    void 없는_업데이트는_404() {
        assertThatThrownBy(() -> service.toggle(404L, 7L)).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus().value()).isEqualTo(404));
        verify(pinRepository, never()).save(any());
    }
}

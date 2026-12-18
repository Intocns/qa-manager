package com.qamanager.projectupdate;

import com.qamanager.common.ApiException;
import com.qamanager.project.Project;
import com.qamanager.qa.item.QaItem;
import com.qamanager.qa.item.QaItemRepository;
import com.qamanager.qa.shared.QaPriority;
import com.qamanager.qa.shared.QaStatus;
import com.qamanager.testing.TestCase;
import com.qamanager.testing.TestCaseRepository;
import com.qamanager.testing.TestRun;
import com.qamanager.testing.TestRunCase;
import com.qamanager.testing.TestRunCaseRepository;
import com.qamanager.testing.TestRunSuiteRepository;
import com.qamanager.testing.TestRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * UpdateDuplicateService 단위 테스트.
 * - 새 업데이트는 같은 프로젝트·진행중·목록 맨 위, 설명은 생략 시 원본 것
 * - 테스트 런은 항상 복제. 결과 복제 옵션에 따라 결과를 유지하거나 대기로 초기화
 * - QA 복제 옵션: 켜면 실행 항목의 QA 링크가 복제본을 가리키고, 끄면 QA 를 건드리지 않는다
 */
@ExtendWith(MockitoExtension.class)
class UpdateDuplicateServiceTest {

    private static final long SOURCE_ID = 1L;
    private static final long SOURCE_RUN_ID = 7L;
    private static final long SOURCE_QA_ID = 5L;
    private static final long COPIED_QA_ID = 500L;

    @Mock ProjectUpdateRepository updateRepository;
    @Mock QaItemRepository qaRepository;
    @Mock TestRunRepository runRepository;
    @Mock TestRunCaseRepository runCaseRepository;
    @Mock TestRunSuiteRepository runSuiteRepository;
    @Mock TestCaseRepository caseRepository;

    @InjectMocks UpdateDuplicateService service;

    @Captor ArgumentCaptor<ProjectUpdate> updateCaptor;
    @Captor ArgumentCaptor<TestRun> runCaptor;
    @Captor ArgumentCaptor<List<TestRunCase>> casesCaptor;

    private Project project;

    @BeforeEach
    void setUp() {
        project = mock(Project.class);
        lenient().when(project.getId()).thenReturn(10L);
        ProjectUpdate source = new ProjectUpdate(project, "v1.0", "원본", "원본 설명", UpdateStatus.RELEASED, 3);
        lenient().when(updateRepository.findById(SOURCE_ID)).thenReturn(Optional.of(source));
        lenient().when(updateRepository.findFirstByProjectIdOrderBySortOrderAsc(10L)).thenReturn(Optional.of(source));
        lenient().when(updateRepository.save(any(ProjectUpdate.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(runRepository.save(any(TestRun.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    /** 종료된 런 1개 + FAIL(메모·QA 링크) 실행 항목 1개 */
    private void givenClosedRunWithFailedCase() {
        // id 는 DB 가 채우는 값이라 실제 엔티티에 spy 로 id 만 입힌다
        TestRun run = spy(new TestRun(SOURCE_ID, "회귀 테스트"));
        run.setClosed(true);
        when(run.getId()).thenReturn(SOURCE_RUN_ID);
        when(runRepository.findByUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(List.of(run));

        TestCase testCase = mock(TestCase.class);
        when(testCase.getId()).thenReturn(40L);
        when(testCase.getTitle()).thenReturn("로그인");
        when(testCase.getStepsJson()).thenReturn("[]");
        when(testCase.getPriority()).thenReturn("high");
        TestRunCase item = new TestRunCase(SOURCE_RUN_ID, testCase, 0, "PC");
        item.recordResult(TestRunCase.Slot.MAIN, "FAIL", "버튼이 안 눌림", SOURCE_QA_ID, 7L);
        when(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(SOURCE_RUN_ID)).thenReturn(List.of(item));
    }

    private UpdateDto.DuplicateRequest request(boolean copyQa, boolean copyResults) {
        return new UpdateDto.DuplicateRequest(" v1.1 ", " 복제본 ", null, copyQa, copyResults, null);
    }

    private QaItem qa(long id, QaStatus status) {
        QaItem qa = mock(QaItem.class);
        lenient().when(qa.getId()).thenReturn(id);
        lenient().when(qa.getTitle()).thenReturn("QA " + id);
        when(qa.getStatus()).thenReturn(status);
        lenient().when(qa.getPriority()).thenReturn(QaPriority.HIGH);
        lenient().when(qa.getImages()).thenReturn(List.of());
        return qa;
    }

    @Test
    @DisplayName("확인완료 QA 제외를 켜면 확인완료 상태는 복제하지 않는다")
    void excludeConfirmed_skipsConfirmedQa() {
        when(runRepository.findByUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(List.of());
        List<QaItem> sources = List.of(qa(5L, QaStatus.CONFIRMED), qa(6L, QaStatus.NEEDS_FIX));
        when(qaRepository.findAllByProjectUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(sources);
        when(qaRepository.save(any(QaItem.class))).thenAnswer(inv -> inv.getArgument(0));

        service.duplicate(SOURCE_ID, new UpdateDto.DuplicateRequest("v1.1", "복제본", null, true, false, true));

        ArgumentCaptor<QaItem> qaCaptor = ArgumentCaptor.forClass(QaItem.class);
        verify(qaRepository).save(qaCaptor.capture());
        assertThat(qaCaptor.getValue().getStatus()).isEqualTo(QaStatus.NEEDS_FIX);
    }

    @Test
    @DisplayName("확인완료 QA 제외를 안 보내면 확인완료 QA 도 복제한다")
    void withoutExclude_copiesConfirmedQa() {
        when(runRepository.findByUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(List.of());
        List<QaItem> sources = List.of(qa(5L, QaStatus.CONFIRMED), qa(6L, QaStatus.NEEDS_FIX));
        when(qaRepository.findAllByProjectUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(sources);
        when(qaRepository.save(any(QaItem.class))).thenAnswer(inv -> inv.getArgument(0));

        service.duplicate(SOURCE_ID, request(true, false));

        verify(qaRepository, times(2)).save(any(QaItem.class));
    }

    @Test
    @DisplayName("QA 복제를 끄면 확인완료 제외는 무시된다")
    void excludeConfirmed_ignoredWithoutQaCopy() {
        when(runRepository.findByUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(List.of());

        service.duplicate(SOURCE_ID, new UpdateDto.DuplicateRequest("v1.1", "복제본", null, false, false, true));

        verifyNoInteractions(qaRepository);
    }

    @Test
    @DisplayName("새 업데이트는 같은 프로젝트·진행중·맨 위에 만들고, 설명을 생략하면 원본 설명을 쓴다")
    void createsUpdateOnTop() {
        when(runRepository.findByUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(List.of());

        service.duplicate(SOURCE_ID, request(false, false));

        verify(updateRepository).save(updateCaptor.capture());
        ProjectUpdate created = updateCaptor.getValue();
        assertThat(created.getProject()).isSameAs(project);
        assertThat(created.getVersion()).isEqualTo("v1.1");
        assertThat(created.getTitle()).isEqualTo("복제본");
        assertThat(created.getDescription()).isEqualTo("원본 설명");
        assertThat(created.getStatus()).isEqualTo(UpdateStatus.IN_PROGRESS);
        assertThat(created.getSortOrder()).isEqualTo(2);
        verifyNoInteractions(qaRepository);
    }

    @Test
    @DisplayName("결과 복제를 끄면 실행 항목은 대기 상태로, 런은 진행중으로 시작한다")
    void withoutResults_resetsToPending() {
        givenClosedRunWithFailedCase();

        service.duplicate(SOURCE_ID, request(false, false));

        verify(runRepository).save(runCaptor.capture());
        assertThat(runCaptor.getValue().getName()).isEqualTo("회귀 테스트");
        assertThat(runCaptor.getValue().getClosedAt()).isNull();

        verify(runCaseRepository).saveAll(casesCaptor.capture());
        TestRunCase copied = casesCaptor.getValue().get(0);
        assertThat(copied.getTitle()).isEqualTo("로그인");
        assertThat(copied.getPlatform()).isEqualTo("PC");
        assertThat(copied.getCaseId()).isEqualTo(40L);
        assertThat(copied.getResult()).isEqualTo("PENDING");
        assertThat(copied.getNote()).isNull();
        assertThat(copied.getQaItemId()).isNull();
        assertThat(copied.getExecutedAt()).isNull();
    }

    @Test
    @DisplayName("결과 복제를 켜면 결과·메모·종료 여부를 유지하고, QA 를 복제하지 않았으면 원본 QA 링크를 유지한다")
    void withResults_keepsResultAndOriginalQaLink() {
        givenClosedRunWithFailedCase();

        service.duplicate(SOURCE_ID, request(false, true));

        verify(runRepository).save(runCaptor.capture());
        assertThat(runCaptor.getValue().getClosedAt()).isNotNull();

        verify(runCaseRepository).saveAll(casesCaptor.capture());
        TestRunCase copied = casesCaptor.getValue().get(0);
        assertThat(copied.getResult()).isEqualTo("FAIL");
        assertThat(copied.getNote()).isEqualTo("버튼이 안 눌림");
        assertThat(copied.getExecutedAt()).isNotNull();
        assertThat(copied.getQaItemId()).isEqualTo(SOURCE_QA_ID);
    }

    @Test
    @DisplayName("QA 도 복제하면 새 업데이트에 QA 를 만들고, 실행 항목의 QA 링크는 복제본을 가리킨다")
    void withQaItems_remapsQaLink() {
        givenClosedRunWithFailedCase();
        QaItem sourceQa = mock(QaItem.class);
        when(sourceQa.getId()).thenReturn(SOURCE_QA_ID);
        when(sourceQa.getTitle()).thenReturn("버튼 오류");
        when(sourceQa.getStatus()).thenReturn(QaStatus.IN_PROGRESS);
        when(sourceQa.getPriority()).thenReturn(QaPriority.HIGH);
        when(sourceQa.getImages()).thenReturn(List.of());
        when(qaRepository.findAllByProjectUpdateIdOrderByIdAsc(SOURCE_ID)).thenReturn(List.of(sourceQa));
        when(qaRepository.save(any(QaItem.class))).thenAnswer(inv -> {
            QaItem saved = spy((QaItem) inv.getArgument(0));
            when(saved.getId()).thenReturn(COPIED_QA_ID);
            return saved;
        });

        service.duplicate(SOURCE_ID, request(true, true));

        ArgumentCaptor<QaItem> qaCaptor = ArgumentCaptor.forClass(QaItem.class);
        verify(qaRepository).save(qaCaptor.capture());
        verify(updateRepository).save(updateCaptor.capture());
        QaItem copiedQa = qaCaptor.getValue();
        assertThat(copiedQa.getProjectUpdate()).isSameAs(updateCaptor.getValue());
        assertThat(copiedQa.getTitle()).isEqualTo("버튼 오류");
        assertThat(copiedQa.getStatus()).isEqualTo(QaStatus.IN_PROGRESS);
        assertThat(copiedQa.getPriority()).isEqualTo(QaPriority.HIGH);

        verify(runCaseRepository).saveAll(casesCaptor.capture());
        assertThat(casesCaptor.getValue().get(0).getQaItemId()).isEqualTo(COPIED_QA_ID);
    }

    @Test
    @DisplayName("업데이트 복제의 런도 최신 TC 내용을 담고, 수행 내용이 바뀐 항목은 결과를 유지해도 대기로 시작한다")
    void copiesLatestCaseContent() {
        givenClosedRunWithFailedCase();
        TestCase latest = new TestCase(10L, null, "로그인 (2단계 인증)", null, "[]", "P0", TestCase.Origin.MANUAL, null);
        org.springframework.test.util.ReflectionTestUtils.setField(latest, "id", 40L);
        when(caseRepository.findAllById(List.of(40L))).thenReturn(List.of(latest));

        service.duplicate(SOURCE_ID, request(false, true));

        verify(runCaseRepository).saveAll(casesCaptor.capture());
        TestRunCase copied = casesCaptor.getValue().get(0);
        assertThat(copied.getTitle()).isEqualTo("로그인 (2단계 인증)");
        assertThat(copied.getPriority()).isEqualTo("P0");
        assertThat(copied.getResult()).isEqualTo("PENDING");
        assertThat(copied.getQaItemId()).isNull();
    }

    @Test
    @DisplayName("원본 업데이트가 없으면 404")
    void missingSource_notFound() {
        when(updateRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.duplicate(99L, request(false, false)))
            .isInstanceOf(ApiException.class);
        verify(updateRepository, never()).save(any());
    }
}

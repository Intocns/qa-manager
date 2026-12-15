package com.qamanager.testing;

import com.qamanager.common.ApiException;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.project.ProjectRepository;
import com.qamanager.projectupdate.ProjectUpdateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestingServiceTest {

    @Mock TestSuiteRepository suiteRepository;
    @Mock TestCaseRepository caseRepository;
    @Mock TestFlowRepository flowRepository;
    @Mock TestRunRepository runRepository;
    @Mock TestRunCaseRepository runCaseRepository;
    @Mock TestRunSuiteRepository runSuiteRepository;
    @Mock TeamMemberRepository memberRepository;
    @Mock ProjectRepository projectRepository;
    @Mock ProjectUpdateRepository updateRepository;
    @Mock TestAssignmentService assignments;
    @InjectMocks TestingService service;

    @Captor ArgumentCaptor<List<TestRunCase>> runCasesCaptor;

    @Test
    void 중요도는_P0_P2_로_정규화하고_예전_값도_변환한다() {
        assertThat(TestPriority.normalize(null)).isEqualTo("P1");
        assertThat(TestPriority.normalize("p0")).isEqualTo("P0");
        assertThat(TestPriority.normalize("critical")).isEqualTo("P0");
        assertThat(TestPriority.normalize("high")).isEqualTo("P0");
        assertThat(TestPriority.normalize("medium")).isEqualTo("P1");
        assertThat(TestPriority.normalize("low")).isEqualTo("P2");
        assertThatThrownBy(() -> TestPriority.normalize("P3")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 런을_만들면_케이스가_속한_스위트마다_런_시나리오가_생기고_실행_항목이_연결된다() {
        TestSuite later = suite(20L, "로그인", 1);
        TestSuite first = suite(10L, "진입", 0);
        TestCase a = testCase(1L, 20L);
        TestCase b = testCase(2L, 10L);
        TestCase loose = testCase(3L, null);
        when(updateRepository.existsById(5L)).thenReturn(true);
        when(caseRepository.findByIdIn(List.of(1L, 2L, 3L))).thenReturn(List.of(a, b, loose));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 100L));
        when(suiteRepository.findAllById(any())).thenReturn(List.of(later, first));
        AtomicLong runSuiteIds = new AtomicLong(500);
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), runSuiteIds.incrementAndGet()));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));

        service.createRun(5L, new TestingDto.RunCreateRequest("1차", List.of(1L, 2L, 3L), List.of("IOS", "ANDROID")));

        // 스위트 정렬 순서대로: 진입(10) → 501, 로그인(20) → 502
        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        List<TestRunCase> items = runCasesCaptor.getValue();
        assertThat(items).hasSize(6);
        assertThat(items).extracting(TestRunCase::getRunSuiteId).containsExactly(502L, 502L, 501L, 501L, null, null);
        assertThat(items.get(0).getCode()).isEqualTo("TC-1");
    }

    @Test
    void 런_시나리오는_스위트의_중요도_사전조건_예상결과를_복사해_두고_복제에도_따라간다() {
        TestSuite s = suite(10L, "진입", 0);
        s.updateDetails(null, null, null, null, null, "P0", "로그인 상태", "AI 스캔 진입", null);

        TestRunSuite rs = new TestRunSuite(100L, s, 0);
        s.updateDetails(null, null, null, null, null, "P2", "바뀐 조건", "", null); // 원본이 바뀌어도 스냅샷 유지
        TestRunSuite copy = TestRunSuite.copyOf(rs, 200L, false);

        for (TestRunSuite x : List.of(rs, copy)) {
            assertThat(x.getPriority()).isEqualTo("P0");
            assertThat(x.getPrecondition()).isEqualTo("로그인 상태");
            assertThat(x.getExpectedResult()).isEqualTo("AI 스캔 진입");
        }
    }

    @Test
    void 결과를_기록하면_테스터가_남고_미수행으로_되돌리면_지워진다() {
        TestRunCase item = new TestRunCase(100L, testCase(1L, null), 0, "IOS");
        when(runCaseRepository.findById(9L)).thenReturn(Optional.of(item));

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("NT", null, null), 7L);
        assertThat(item.getResult()).isEqualTo("NT");
        assertThat(item.getExecutedBy()).isEqualTo(7L);

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PENDING", null, null), 7L);
        assertThat(item.getExecutedBy()).isNull();
        assertThat(item.getExecutedAt()).isNull();

        assertThatThrownBy(() -> service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("WHAT", null, null), 7L))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void 케이스_수행_이력은_최신_런부터_묶고_내용이_바뀐_런을_표시한다() {
        TestCase tc = testCase(1L, null);
        TestRunCase oldIos = withId(new TestRunCase(100L, tc, 0, "IOS"), 11L);
        TestRunCase newIos = withId(new TestRunCase(200L, tc, 0, "IOS"), 21L);
        TestRunCase newAnd = withId(new TestRunCase(200L, tc, 0, "ANDROID"), 22L);
        oldIos.recordResult("FAIL", null, null, 7L);
        newAnd.recordResult("PASS", null, null, 8L);
        ReflectionTestUtils.setField(tc, "title", "고친 제목"); // 100 런 이후 케이스 수정, 200 런은 고친 뒤 복사했다고 가정
        ReflectionTestUtils.setField(newIos, "title", "고친 제목");
        ReflectionTestUtils.setField(newAnd, "title", "고친 제목");
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findByCaseIdIn(List.of(1L))).thenReturn(List.of(oldIos, newIos, newAnd));
        when(runRepository.findAllById(any())).thenReturn(List.of(
            withId(new TestRun(5L, "1차"), 100L), withId(new TestRun(6L, "2차"), 200L)));

        List<TestingDto.CaseRunHistory> history = service.listCaseRuns(1L);

        assertThat(history).extracting(TestingDto.CaseRunHistory::runName).containsExactly("2차", "1차");
        assertThat(history.get(0).snapshotChanged()).isFalse();
        assertThat(history.get(1).snapshotChanged()).isTrue();
        assertThat(history.get(0).items()).extracting(TestingDto.CaseRunItem::platform).containsExactly("IOS", "ANDROID");

        when(caseRepository.findByProjectIdOrderByIdAsc(1L)).thenReturn(List.of(tc));
        TestingDto.CaseLastResult last = service.listCaseLastResults(1L).get(0);
        assertThat(last.runId()).isEqualTo(200L);
        assertThat(last.results()).containsExactlyInAnyOrder("PENDING", "PASS");
        assertThat(last.lastExecutedAt()).isNotNull();
        assertThat(last.changedSinceRun()).isFalse();

        // 사전 조건·테스트 데이터도 비교한다. 비어 있음(null)과 빈 문자열은 같다.
        ReflectionTestUtils.setField(tc, "precondition", "");
        assertThat(TestingService.contentChanged(newIos, tc)).isFalse();
        ReflectionTestUtils.setField(tc, "testData", "계정 A");
        assertThat(TestingService.contentChanged(newIos, tc)).isTrue();
        assertThat(service.listCaseLastResults(1L).get(0).changedSinceRun()).isTrue();
    }

    @Test
    void 런_복제는_결과와_시나리오_정보까지_그대로_새_런에_옮긴다() {
        TestRunSuite rs = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 7L);
        TestRunCase item = withId(new TestRunCase(100L, 7L, testCase(1L, 10L), 0, "IOS"), 11L);
        item.recordResult("FAIL", "버튼 안 보임", 55L, 8L);
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 200L));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(rs));
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 70L));
        when(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(item));
        when(runRepository.findById(200L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차 (복제)"), 200L)));

        service.duplicateRun(100L, " ");

        org.mockito.ArgumentCaptor<TestRun> runCaptor = org.mockito.ArgumentCaptor.forClass(TestRun.class);
        org.mockito.Mockito.verify(runRepository).save(runCaptor.capture());
        assertThat(runCaptor.getValue().getName()).isEqualTo("1차 (복제)");
        assertThat(runCaptor.getValue().getUpdateId()).isEqualTo(5L);
        assertThat(runCaptor.getValue().getClosedAt()).isNull();
        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        TestRunCase copy = runCasesCaptor.getValue().get(0);
        assertThat(copy.getRunId()).isEqualTo(200L);
        assertThat(copy.getRunSuiteId()).isEqualTo(70L);
        assertThat(copy.getResult()).isEqualTo("FAIL");
        assertThat(copy.getNote()).isEqualTo("버튼 안 보임");
        assertThat(copy.getQaItemId()).isEqualTo(55L);
        assertThat(copy.getExecutedBy()).isEqualTo(8L);

        when(runRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.duplicateRun(999L, null)).isInstanceOf(ApiException.class);
    }

    @Test
    void 런_시나리오_수정은_상태와_결과_값을_검증한다() {
        TestRunSuite rs = new TestRunSuite(100L, suite(10L, "진입", 0), 0);
        when(runSuiteRepository.findById(1L)).thenReturn(Optional.of(rs));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));

        assertThatThrownBy(() -> service.updateRunSuite(1L, new TestingDto.RunSuiteUpdateRequest(
            null, null, null, "WHAT", "PASS", null, null, null, null), 7L)).isInstanceOf(ApiException.class);

        service.updateRunSuite(1L, new TestingDto.RunSuiteUpdateRequest(
            null, null, null, "DONE", "PASS", " 결함 2건 ", null, null, null), 7L);
        assertThat(rs.getStatus()).isEqualTo("DONE");
        assertThat(rs.getNote()).isEqualTo("결함 2건");
    }

    @Test
    void 스위트_안_순서를_바꾸면_쓰던_순번을_새_순서대로_나눠_갖는다() {
        TestCase a = testCase(1L, 10L);
        TestCase b = testCase(2L, 10L);
        TestCase c = testCase(3L, 10L);
        a.changeSortOrder(4);
        b.changeSortOrder(7);
        c.changeSortOrder(9);
        when(suiteRepository.existsById(10L)).thenReturn(true);
        when(caseRepository.findBySuiteId(10L)).thenReturn(List.of(a, b, c));

        service.reorderSuiteCases(10L, List.of(3L, 1L, 2L));

        assertThat(List.of(c.getSortOrder(), a.getSortOrder(), b.getSortOrder())).containsExactly(4, 7, 9);
        assertThatThrownBy(() -> service.reorderSuiteCases(10L, List.of(1L, 2L)))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void 스위트_중요도는_정해진_값만_받는다() {
        TestSuite s = suite(10L, "진입", 0);
        when(suiteRepository.findById(10L)).thenReturn(Optional.of(s));

        service.updateSuite(10L, new TestingDto.SuiteUpdateRequest(null, null, null, null, null, null, null,
            "p0", "로그인 상태", null, null));
        assertThat(s.getPriority()).isEqualTo("P0");
        assertThat(s.getPrecondition()).isEqualTo("로그인 상태");

        assertThatThrownBy(() -> service.updateSuite(10L, new TestingDto.SuiteUpdateRequest(null, null, null, null,
            null, null, null, "P3", null, null, null))).isInstanceOf(ApiException.class);
    }

    private static TestSuite suite(Long id, String name, int order) {
        return withId(new TestSuite(1L, name, order), id);
    }

    private static TestCase testCase(Long id, Long suiteId) {
        TestCase c = new TestCase(1L, suiteId, "케이스" + id, null, "[]", "P1", TestCase.Origin.MANUAL, null);
        c.updateDetails("TC-" + id, null, null, null, null, null);
        return withId(c, id);
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}

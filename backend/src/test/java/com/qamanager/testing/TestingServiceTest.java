package com.qamanager.testing;

import com.qamanager.common.ApiException;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.project.Project;
import com.qamanager.project.ProjectRepository;
import com.qamanager.projectupdate.ProjectUpdate;
import com.qamanager.projectupdate.ProjectUpdateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import static org.assertj.core.api.Assertions.tuple;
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
    @Mock TestCaseHistoryRepository historyRepository;
    @InjectMocks TestingService service;

    @Captor ArgumentCaptor<List<TestRunCase>> runCasesCaptor;
    @Captor ArgumentCaptor<TestCaseHistory> historyCaptor;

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
        updateInProject(5L, 1L);
        when(caseRepository.findByIdIn(List.of(1L, 2L, 3L))).thenReturn(List.of(a, b, loose));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 100L));
        when(suiteRepository.findAllById(any())).thenReturn(List.of(later, first));
        AtomicLong runSuiteIds = new AtomicLong(500);
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), runSuiteIds.incrementAndGet()));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));

        service.createRun(5L, new TestingDto.RunCreateRequest("1차", List.of(1L, 2L, 3L), List.of("IOS", "ANDROID")), 7L);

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
        when(runCaseRepository.findForUpdateById(9L)).thenReturn(Optional.of(item));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("NT", null, null), 7L);
        assertThat(item.getResult()).isEqualTo("NT");
        assertThat(item.getExecutedBy()).isEqualTo(7L);

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PENDING", null, null), 7L);
        assertThat(item.getExecutedBy()).isNull();
        assertThat(item.getExecutedAt()).isNull();

        assertThatThrownBy(() -> service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("WHAT", null, null), 7L))
            .isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "PENDING,PENDING,PENDING", "PASS,PENDING,PASS", "NT,PENDING,NT", "FAIL,PENDING,FAIL",
        "PENDING,FAIL,FAIL", "PENDING,PASS,PENDING", "PENDING,BLOCKED,PENDING", "PENDING,NA,PENDING",
        "PASS,FAIL,FAIL", "FAIL,PASS,FAIL", "BLOCKED,FAIL,FAIL", "PASS,BLOCKED,BLOCKED",
        "NT,PASS,PASS", "PASS,SKIP,PASS", "SKIP,NT,NT", "NA,SKIP,SKIP", "NA,NA,NA",
    })
    void 정과_부의_결과를_OS_결과_하나로_합친다(String main, String sub, String expected) {
        assertThat(TestRunCase.combine(main, sub)).isEqualTo(expected);
    }

    @Test
    void 정과_부는_서로의_결과를_덮어쓰지_않고_되돌리면_다시_합친다() {
        TestRunCase item = runCaseWithOwners(3L, 4L);

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("FAIL", "부 메모", null), 4L);
        assertThat(item.getResult()).isEqualTo("FAIL"); // 정이 하기 전이어도 Fail 은 바로 반영
        assertThat(item.getMainResult()).isEqualTo("PENDING");

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PASS", "정 메모", null), 3L);
        assertThat(item.getResult()).isEqualTo("FAIL");
        assertThat(List.of(item.getMainResult(), item.getNote(), item.getExecutedBy())).containsExactly("PASS", "정 메모", 3L);
        assertThat(List.of(item.getSubResult(), item.getSubNote(), item.getSubExecutedBy())).containsExactly("FAIL", "부 메모", 4L);

        var out = service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PENDING", null, null), 4L);
        assertThat(out.result()).isEqualTo("PASS");
        assertThat(out.sub()).isEqualTo(new TestingDto.SubResult("PENDING", "부 메모", null, null));
    }

    @Test
    void 역할을_안_보내면_그_OS의_정이_아닌_부담당자만_부의_칸에_남긴다() {
        TestRunCase item = runCaseWithOwners(3L, 4L);
        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PASS", null, null), 8L); // 담당자가 아닌 사람
        assertThat(item.getMainResult()).isEqualTo("PASS");
        assertThat(item.getSubResult()).isEqualTo("PENDING");

        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("BLOCKED", null, null, "SUB"), 8L); // 대신 기록
        assertThat(item.getSubResult()).isEqualTo("BLOCKED");
        assertThat(item.getSubExecutedBy()).isEqualTo(8L);

        TestRunCase both = runCaseWithOwners(4L, 4L); // 정과 부를 겸한다
        service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PASS", null, null), 4L);
        assertThat(both.getMainResult()).isEqualTo("PASS");
        assertThat(both.getSubResult()).isEqualTo("PENDING");
    }

    @Test
    void 부담당자가_없으면_부의_칸은_400_이지만_이미_남긴_기록은_고칠_수_있다() {
        TestRunCase item = runCaseWithOwners(3L, null);
        TestingDto.RunCaseUpdateRequest sub = new TestingDto.RunCaseUpdateRequest("PENDING", "", null, "SUB");
        assertStatus(400, () -> service.updateRunCase(9L, sub, 3L));
        assertStatus(400, () -> service.updateRunCase(9L, new TestingDto.RunCaseUpdateRequest("PASS", null, null, "REVIEWER"), 3L));

        item.recordResult(TestRunCase.Slot.SUB, "FAIL", "해제 전 기록", null, 4L);
        assertThat(item.getResult()).isEqualTo("FAIL");
        service.updateRunCase(9L, sub, 3L);
        assertThat(item.getResult()).isEqualTo("PENDING");
        assertThat(item.hasSubRecord()).isFalse();
    }

    /** 실행 항목 9 (iOS) — 시나리오 7 에 정(iOS)과 부를 둔다 */
    private TestRunCase runCaseWithOwners(Long main, Long sub) {
        TestRunSuite rs = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 7L);
        rs.assignOwner("IOS", main);
        rs.assignOwner("ANDROID", 4L); // 다른 OS의 담당은 영향을 주지 않는다
        rs.assign(sub, null);
        TestRunCase item = withId(new TestRunCase(100L, 7L, testCase(1L, 10L), 0, "IOS"), 9L);
        when(runCaseRepository.findForUpdateById(9L)).thenReturn(Optional.of(item));
        when(runSuiteRepository.findById(7L)).thenReturn(Optional.of(rs));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        return item;
    }

    @Test
    void 케이스_수행_이력은_최신_런부터_묶고_내용이_바뀐_런을_표시한다() {
        TestCase tc = testCase(1L, null);
        TestRunCase oldIos = withId(new TestRunCase(100L, tc, 0, "IOS"), 11L);
        TestRunCase newIos = withId(new TestRunCase(200L, tc, 0, "IOS"), 21L);
        TestRunCase newAnd = withId(new TestRunCase(200L, tc, 0, "ANDROID"), 22L);
        oldIos.recordResult(TestRunCase.Slot.MAIN, "FAIL", null, null, 7L);
        newAnd.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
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
        item.recordResult(TestRunCase.Slot.MAIN, "FAIL", "버튼 안 보임", 55L, 8L);
        item.recordResult(TestRunCase.Slot.SUB, "PASS", "부는 정상", null, 9L);
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 200L));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(rs));
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 70L));
        when(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(item));
        when(runRepository.findById(200L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차 (복제)"), 200L)));

        service.duplicateRun(100L, " ", true);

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
        assertThat(copy.getMainResult()).isEqualTo("FAIL");
        assertThat(copy.getSubResult()).isEqualTo("PASS");
        assertThat(copy.getSubNote()).isEqualTo("부는 정상");
        assertThat(copy.getSubExecutedBy()).isEqualTo(9L);
        assertThat(copy.getSubExecutedAt()).isNotNull();

        when(runRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.duplicateRun(999L, null, true)).isInstanceOf(ApiException.class);
    }

    @Test
    void 런_복제에서_점검_상태를_유지하지_않으면_담당자만_남고_모두_대기로_최신_TC_내용으로_시작한다() {
        TestRunSuite rs = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 7L);
        rs.assignOwner("IOS", 3L);
        ReflectionTestUtils.setField(rs, "note", "지난 회차 메모");
        TestRunCase item = withId(new TestRunCase(100L, 7L, testCase(1L, 10L), 0, "IOS"), 11L);
        item.recordResult(TestRunCase.Slot.MAIN, "FAIL", "버튼 안 보임", 55L, 8L);
        item.recordResult(TestRunCase.Slot.SUB, "PASS", "부는 정상", null, 9L);
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 200L));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(rs));
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 70L));
        when(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(item));
        when(runRepository.findById(200L)).thenReturn(Optional.of(withId(new TestRun(5L, "2차"), 200L)));
        TestCase edited = testCase(1L, 10L);
        ReflectionTestUtils.setField(edited, "title", "수정된 케이스");
        ReflectionTestUtils.setField(edited, "stepsJson", "[{\"action\":\"새 단계\"}]");
        when(caseRepository.findAllById(List.of(1L))).thenReturn(List.of(edited));

        service.duplicateRun(100L, "2차", false);

        org.mockito.ArgumentCaptor<TestRunSuite> suiteCaptor = org.mockito.ArgumentCaptor.forClass(TestRunSuite.class);
        org.mockito.Mockito.verify(runSuiteRepository).save(suiteCaptor.capture());
        assertThat(suiteCaptor.getValue().getOwners()).containsEntry("IOS", 3L);
        assertThat(suiteCaptor.getValue().getNote()).isNull();
        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        TestRunCase copy = runCasesCaptor.getValue().get(0);
        assertThat(copy.getPlatform()).isEqualTo("IOS");
        assertThat(copy.getTitle()).isEqualTo("수정된 케이스");
        assertThat(copy.getStepsJson()).contains("새 단계");
        assertThat(copy.getCaseUpdatedAt()).isNotNull();
        assertThat(copy.getResult()).isEqualTo("PENDING");
        assertThat(copy.getNote()).isNull();
        assertThat(copy.getQaItemId()).isNull();
        assertThat(copy.getExecutedBy()).isNull();
        assertThat(copy.getMainResult()).isEqualTo("PENDING");
        assertThat(copy.hasSubRecord()).isFalse();
        assertThat(copy.getSubExecutedBy()).isNull();
    }

    @Test
    void 런_복제는_최신_TC_내용을_담는다() {
        TestRunCase item = withId(new TestRunCase(100L, null, testCase(1L, null), 0, "IOS"), 11L);
        TestCase edited = testCase(1L, null);
        edited.update(null, "수정된 케이스", "로그인 상태", "[{\"action\":\"새 단계\"}]", "P0");
        givenRunToDuplicate(item);
        when(caseRepository.findAllById(List.of(1L))).thenReturn(List.of(edited));

        service.duplicateRun(100L, "2차", false);

        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        TestRunCase copy = runCasesCaptor.getValue().get(0);
        assertThat(copy.getTitle()).isEqualTo("수정된 케이스");
        assertThat(copy.getPrecondition()).isEqualTo("로그인 상태");
        assertThat(copy.getStepsJson()).contains("새 단계");
        assertThat(copy.getPriority()).isEqualTo("P0");
        assertThat(copy.getCaseId()).isEqualTo(1L);
    }

    @Test
    void 결과를_유지한_런_복제에서_수행_내용이_바뀐_항목만_대기로_시작한다() {
        TestRunCase same = withId(new TestRunCase(100L, null, testCase(1L, null), 0, "IOS"), 11L);
        same.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
        TestRunCase changed = withId(new TestRunCase(100L, null, testCase(2L, null), 1, "IOS"), 12L);
        changed.recordResult(TestRunCase.Slot.MAIN, "FAIL", "버튼 안 보임", 55L, 8L);
        changed.recordResult(TestRunCase.Slot.SUB, "PASS", "부는 정상", null, 9L);
        TestRunCase priorityOnly = withId(new TestRunCase(100L, null, testCase(3L, null), 2, "IOS"), 13L);
        priorityOnly.recordResult(TestRunCase.Slot.MAIN, "PASS", "메모", null, 8L);
        TestCase editedTitle = testCase(2L, null);
        editedTitle.update(null, "수정된 케이스", null, null, null);
        TestCase editedPriority = testCase(3L, null);
        editedPriority.update(null, null, null, null, "P0");
        givenRunToDuplicate(same, changed, priorityOnly);
        when(caseRepository.findAllById(List.of(1L, 2L, 3L))).thenReturn(List.of(testCase(1L, null), editedTitle, editedPriority));

        service.duplicateRun(100L, "2차", true);

        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        List<TestRunCase> copies = runCasesCaptor.getValue();
        assertThat(copies.get(0).getResult()).isEqualTo("PASS");
        TestRunCase reset = copies.get(1);
        assertThat(reset.getTitle()).isEqualTo("수정된 케이스");
        assertThat(reset.getResult()).isEqualTo("PENDING");
        assertThat(reset.getMainResult()).isEqualTo("PENDING");
        assertThat(reset.hasSubRecord()).isFalse();
        assertThat(reset.getNote()).isNull();
        assertThat(reset.getQaItemId()).isNull();
        assertThat(reset.getExecutedBy()).isNull();
        assertThat(copies.get(2).getResult()).isEqualTo("PASS");
        assertThat(copies.get(2).getNote()).isEqualTo("메모");
        assertThat(copies.get(2).getPriority()).isEqualTo("P0");
    }

    @Test
    void 삭제된_TC_는_옛_스냅샷으로_복제된다() {
        TestRunCase item = withId(new TestRunCase(100L, null, testCase(1L, null), 0, "IOS"), 11L);
        item.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
        givenRunToDuplicate(item);
        when(caseRepository.findAllById(List.of(1L))).thenReturn(List.of());

        service.duplicateRun(100L, "2차", true);

        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        TestRunCase copy = runCasesCaptor.getValue().get(0);
        assertThat(copy.getTitle()).isEqualTo("케이스1");
        assertThat(copy.getResult()).isEqualTo("PASS");
    }

    private static TestingDto.CaseUpdateRequest edit(String title, tools.jackson.databind.JsonNode steps, String priority, String testData) {
        return new TestingDto.CaseUpdateRequest(null, title, null, steps, priority, null, null, null, null, null, testData);
    }

    @Test
    void TC_제목을_고치면_이력이_남고_진행_중_런의_결과가_초기화된다() {
        TestCase tc = testCase(1L, null);
        TestRunCase ios = withId(new TestRunCase(100L, null, tc, 0, "IOS"), 11L);
        ios.recordResult(TestRunCase.Slot.MAIN, "FAIL", "버튼 안 보임", 55L, 8L);
        ios.recordResult(TestRunCase.Slot.SUB, "PASS", "부는 정상", null, 9L);
        TestRunCase android = withId(new TestRunCase(100L, null, tc, 1, "ANDROID"), 12L);
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findOpenByCaseIdForUpdate(1L)).thenReturn(List.of(ios, android));
        when(runRepository.findAllById(any())).thenReturn(List.of(withId(new TestRun(5L, "1차"), 100L)));

        TestingDto.CaseResponse res = service.updateCase(1L, edit("수정된 케이스", null, null, null), 7L);

        for (TestRunCase item : List.of(ios, android)) {
            assertThat(item.getTitle()).isEqualTo("수정된 케이스");
            assertThat(item.getResult()).isEqualTo("PENDING");
        }
        assertThat(ios.getMainResult()).isEqualTo("PENDING");
        assertThat(ios.getSubResult()).isEqualTo("PENDING");
        assertThat(ios.getNote()).isNull();
        assertThat(ios.getSubNote()).isNull();
        assertThat(ios.getExecutedAt()).isNull();
        assertThat(ios.getExecutedBy()).isNull();
        assertThat(ios.getSubExecutedAt()).isNull();
        assertThat(ios.getSubExecutedBy()).isNull();
        assertThat(ios.getQaItemId()).isEqualTo(55L); // QA 링크는 유지
        assertThat(ios.getCaseUpdatedAt()).isNotNull(); // 실행 화면의 'TC 수정' 표시

        org.mockito.Mockito.verify(historyRepository).save(historyCaptor.capture());
        TestCaseHistory h = historyCaptor.getValue();
        assertThat(h.getCaseId()).isEqualTo(1L);
        assertThat(h.getMemberId()).isEqualTo(7L);
        tools.jackson.databind.JsonNode changes = new tools.jackson.databind.json.JsonMapper().readTree(h.getChangesJson());
        assertThat(changes).hasSize(1);
        assertThat(changes.get(0).get("field").asString()).isEqualTo("title");
        assertThat(changes.get(0).get("before").asString()).isEqualTo("케이스1");
        assertThat(changes.get(0).get("after").asString()).isEqualTo("수정된 케이스");
        tools.jackson.databind.JsonNode resets = new tools.jackson.databind.json.JsonMapper().readTree(h.getResetsJson());
        assertThat(resets).hasSize(1); // 이미 대기였던 ANDROID 는 적지 않는다
        assertThat(resets.get(0).get("runId").asLong()).isEqualTo(100L);
        assertThat(resets.get(0).get("runName").asString()).isEqualTo("1차");
        assertThat(resets.get(0).get("platform").asString()).isEqualTo("IOS");
        assertThat(resets.get(0).get("mainResult").asString()).isEqualTo("FAIL");
        assertThat(resets.get(0).get("subResult").asString()).isEqualTo("PASS");
        assertThat(res.resetRuns()).isEqualTo(1);
        assertThat(res.resetItems()).isEqualTo(1);
    }

    @Test
    void 분기로_나뉜_런의_초기화_내역에는_분기_이름이_남는다() {
        TestCase tc = testCase(1L, 10L);
        TestRunSuite branch = withId(new TestRunSuite(100L, suite(10L, "결제", 0), 0), 7L);
        branch.placeInFlow("n1", "biz", "기업");
        TestRunCase item = withId(new TestRunCase(100L, 7L, tc, 0, null), 11L);
        item.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findOpenByCaseIdForUpdate(1L)).thenReturn(List.of(item));
        when(runRepository.findAllById(any())).thenReturn(List.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runSuiteRepository.findAllById(List.of(7L))).thenReturn(List.of(branch));

        service.updateCase(1L, edit("수정된 케이스", null, null, null), 7L);

        org.mockito.Mockito.verify(historyRepository).save(historyCaptor.capture());
        var reset = new tools.jackson.databind.json.JsonMapper().readTree(historyCaptor.getValue().getResetsJson()).get(0);
        assertThat(reset.get("branchLabel").asString()).isEqualTo("기업");
    }

    @Test
    void 우선순위만_고치면_이력은_남고_결과는_그대로다() {
        TestCase tc = testCase(1L, null);
        TestRunCase item = withId(new TestRunCase(100L, null, tc, 0, null), 11L);
        item.recordResult(TestRunCase.Slot.MAIN, "PASS", "메모", null, 8L);
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findOpenByCaseIdForUpdate(1L)).thenReturn(List.of(item));

        TestingDto.CaseResponse res = service.updateCase(1L, edit(null, null, "P0", null), 7L);

        assertThat(item.getResult()).isEqualTo("PASS");
        assertThat(item.getNote()).isEqualTo("메모");
        assertThat(item.getPriority()).isEqualTo("P0");
        assertThat(item.getCaseUpdatedAt()).isNull();
        org.mockito.Mockito.verify(historyRepository).save(historyCaptor.capture());
        assertThat(historyCaptor.getValue().getChangesJson()).contains("\"field\":\"priority\"").contains("P1").contains("P0");
        assertThat(historyCaptor.getValue().getResetsJson()).isNull();
        assertThat(res.resetRuns()).isZero();
        assertThat(res.resetItems()).isZero();
    }

    @Test
    void 스텝을_고치면_이전과_새_스텝이_이력에_남고_결과가_초기화된다() {
        TestCase tc = testCase(1L, null);
        TestRunCase item = withId(new TestRunCase(100L, null, tc, 0, null), 11L);
        item.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findOpenByCaseIdForUpdate(1L)).thenReturn(List.of(item));
        when(runRepository.findAllById(any())).thenReturn(List.of(withId(new TestRun(5L, "1차"), 100L)));
        var steps = new tools.jackson.databind.json.JsonMapper().readTree("[{\"action\":\"새 단계\",\"expected\":\"보인다\"}]");

        service.updateCase(1L, edit(null, steps, null, null), 7L);

        assertThat(item.getResult()).isEqualTo("PENDING");
        assertThat(item.getStepsJson()).contains("새 단계");
        org.mockito.Mockito.verify(historyRepository).save(historyCaptor.capture());
        var change = new tools.jackson.databind.json.JsonMapper().readTree(historyCaptor.getValue().getChangesJson()).get(0);
        assertThat(change.get("field").asString()).isEqualTo("steps");
        assertThat(change.get("before").isArray()).isTrue();
        assertThat(change.get("before")).isEmpty();
        assertThat(change.get("after").get(0).get("action").asString()).isEqualTo("새 단계");
    }

    @Test
    void 우선순위만_고쳐도_옛_내용으로_수행한_진행_중_항목은_초기화된다() {
        TestCase tc = testCase(1L, null);
        TestRunCase stale = withId(new TestRunCase(100L, null, tc, 0, null), 11L);
        stale.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
        tc.update(null, "이력 기능 전에 고친 제목", null, null, null); // 런 항목은 옛 제목으로 수행됨
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findOpenByCaseIdForUpdate(1L)).thenReturn(List.of(stale));
        when(runRepository.findAllById(any())).thenReturn(List.of(withId(new TestRun(5L, "1차"), 100L)));

        TestingDto.CaseResponse res = service.updateCase(1L, edit(null, null, "P0", null), 7L);

        assertThat(stale.getTitle()).isEqualTo("이력 기능 전에 고친 제목");
        assertThat(stale.getResult()).isEqualTo("PENDING");
        assertThat(res.resetItems()).isEqualTo(1);
    }

    @Test
    void 키_순서만_다른_스텝과_앞뒤_공백은_같은_내용으로_본다() {
        TestCase tc = testCase(1L, null);
        tc.update(null, null, null, "[{\"action\":\"a\",\"expected\":\"b\"}]", null);
        TestRunCase item = new TestRunCase(100L, null, tc, 0, null);
        tc.update(null, "케이스1 ", null, "[{\"expected\":\"b\",\"action\":\"a\"}]", null);
        assertThat(TestingService.contentChanged(item, tc)).isFalse();

        tc.update(null, null, null, "[{\"expected\":\"c\",\"action\":\"a\"}]", null);
        assertThat(TestingService.contentChanged(item, tc)).isTrue();
    }

    @Test
    void 값이_같은_저장은_이력을_남기지_않고_런도_건드리지_않는다() {
        TestCase tc = testCase(1L, null);
        tc.update(null, null, null, "[{\"action\":\"a\",\"expected\":\"b\"}]", null);
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        // 키 순서만 다른 같은 스텝, 같은 제목·중요도, 이미 비어 있는 테스트 데이터 지우기
        var sameSteps = new tools.jackson.databind.json.JsonMapper().readTree("[{\"expected\":\"b\",\"action\":\"a\"}]");

        TestingDto.CaseResponse res = service.updateCase(1L, edit("케이스1", sameSteps, "P1", ""), 7L);

        org.mockito.Mockito.verifyNoInteractions(historyRepository);
        org.mockito.Mockito.verifyNoInteractions(runCaseRepository);
        assertThat(res.resetItems()).isZero();
    }

    @Test
    void TC_수정은_진행_중인_런의_항목만_읽는다() {
        TestCase tc = testCase(1L, null);
        when(caseRepository.findById(1L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findOpenByCaseIdForUpdate(1L)).thenReturn(List.of());

        TestingDto.CaseResponse res = service.updateCase(1L, edit("수정된 케이스", null, null, null), 7L);

        // 종료된 런을 포함하는 다른 조회로 항목을 고치지 않는다
        org.mockito.Mockito.verify(runCaseRepository).findOpenByCaseIdForUpdate(1L);
        org.mockito.Mockito.verifyNoMoreInteractions(runCaseRepository);
        org.mockito.Mockito.verify(historyRepository).save(historyCaptor.capture());
        assertThat(historyCaptor.getValue().getResetsJson()).isNull();
        assertThat(res.resetRuns()).isZero();
    }

    @Test
    void TC_이력은_저장된_순서_그대로_돌려주고_없는_TC는_404다() {
        TestCaseHistory h = withId(new TestCaseHistory(1L, 7L, "[{\"field\":\"title\",\"before\":\"a\",\"after\":\"b\"}]", null), 3L);
        when(caseRepository.existsById(1L)).thenReturn(true);
        when(historyRepository.findByCaseIdOrderByIdDesc(1L)).thenReturn(List.of(h));

        List<TestingDto.CaseHistoryResponse> out = service.listCaseHistory(1L);

        assertThat(out).hasSize(1);
        assertThat(out.get(0).id()).isEqualTo(3L);
        assertThat(out.get(0).memberId()).isEqualTo(7L);
        assertThat(out.get(0).createdAt()).isNotNull();
        assertThat(out.get(0).changes().get(0).get("field").asString()).isEqualTo("title");
        assertThat(out.get(0).resets()).isNull();

        when(caseRepository.existsById(9L)).thenReturn(false);
        assertThatThrownBy(() -> service.listCaseHistory(9L)).isInstanceOf(ApiException.class);
    }

    private void givenRunToDuplicate(TestRunCase... items) {
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 200L));
        when(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(items));
        when(runRepository.findById(200L)).thenReturn(Optional.of(withId(new TestRun(5L, "2차"), 200L)));
    }

    @Test
    void 결과를_유지한_런_복제에서_수정된_TC만_최신_내용으로_바뀌고_대기로_돌아간다() {
        TestRunSuite rs = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 7L);
        TestRunCase same = withId(new TestRunCase(100L, 7L, testCase(1L, 10L), 0, "IOS"), 11L);
        same.recordResult(TestRunCase.Slot.MAIN, "PASS", null, null, 8L);
        TestRunCase changed = withId(new TestRunCase(100L, 7L, testCase(2L, 10L), 1, "IOS"), 12L);
        changed.recordResult(TestRunCase.Slot.MAIN, "FAIL", "버튼 안 보임", 55L, 8L);
        changed.recordResult(TestRunCase.Slot.SUB, "PASS", "부는 정상", null, 9L);
        TestCase edited = testCase(2L, 10L);
        ReflectionTestUtils.setField(edited, "title", "수정된 케이스");
        ReflectionTestUtils.setField(edited, "updatedAt", java.time.LocalDateTime.of(2026, 12, 17, 15, 30));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 200L));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(rs));
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 70L));
        when(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of(same, changed));
        when(runRepository.findById(200L)).thenReturn(Optional.of(withId(new TestRun(5L, "2차"), 200L)));
        when(caseRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(testCase(1L, 10L), edited));

        service.duplicateRun(100L, "2차", true);

        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        TestRunCase keptCopy = runCasesCaptor.getValue().get(0);
        assertThat(keptCopy.getResult()).isEqualTo("PASS");
        assertThat(keptCopy.getCaseUpdatedAt()).isNull();
        TestRunCase updatedCopy = runCasesCaptor.getValue().get(1);
        assertThat(updatedCopy.getTitle()).isEqualTo("수정된 케이스");
        assertThat(updatedCopy.getCaseUpdatedAt()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 17, 15, 30));
        assertThat(updatedCopy.getResult()).isEqualTo("PENDING");
        assertThat(updatedCopy.getMainResult()).isEqualTo("PENDING");
        assertThat(updatedCopy.hasSubRecord()).isFalse();
        assertThat(updatedCopy.getNote()).isNull();
        assertThat(updatedCopy.getQaItemId()).isNull();
        assertThat(updatedCopy.getExecutedBy()).isNull();
    }

    @Test
    void 런_시나리오_수정은_상태와_결과_값을_검증한다() {
        TestRunSuite rs = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 1L);
        when(runSuiteRepository.findById(1L)).thenReturn(Optional.of(rs));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));

        assertThatThrownBy(() -> service.updateRunSuite(1L, new TestingDto.RunSuiteUpdateRequest(
            null, null, null, "WHAT", "PASS", null, null, null, null, null), 7L)).isInstanceOf(ApiException.class);

        service.updateRunSuite(1L, new TestingDto.RunSuiteUpdateRequest(
            null, null, null, "DONE", "PASS", " 결함 2건 ", null, null, null, null), 7L);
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

    @Test
    void items_로_만들면_케이스마다_고른_OS만_순서대로_생기고_빈_OS는_공통_1회다() {
        TestSuite app = suite(10L, "앱", 0);
        TestSuite admin = suite(20L, "관리자 웹", 1);
        updateInProject(5L, 1L);
        stubNewRun();
        List<TestCase> cases = new java.util.ArrayList<>();
        List<TestingDto.RunItemRequest> items = new java.util.ArrayList<>();
        for (long id = 1; id <= 20; id++) {
            cases.add(testCase(id, id <= 10 ? 10L : 20L));
            items.add(new TestingDto.RunItemRequest(id, id <= 10 ? List.of("ANDROID", "IOS") : List.of("PC")));
        }
        cases.add(testCase(21L, null));
        items.add(new TestingDto.RunItemRequest(21L, List.of()));
        when(caseRepository.findByIdIn(any())).thenReturn(cases);
        when(suiteRepository.findAllById(any())).thenReturn(List.of(app, admin));

        service.createRun(5L, new TestingDto.RunCreateRequest("2차", null, null, items, null, null, null), 7L);

        List<TestRunCase> saved = savedRunCases();
        assertThat(saved).hasSize(31); // 앱 10 × 2 + 웹 10 × 1 + 공통 1
        assertThat(saved.subList(0, 3)).extracting(TestRunCase::getPlatform).containsExactly("ANDROID", "IOS", "ANDROID");
        assertThat(saved.get(20).getPlatform()).isEqualTo("PC");
        assertThat(saved.get(30).getPlatform()).isNull();
        assertThat(saved).extracting(TestRunCase::getSortOrder)
            .containsExactlyElementsOf(java.util.stream.IntStream.range(0, 31).boxed().toList());
    }

    @Test
    void 이전_런에서는_담당자와_확인자만_이어받는다() {
        TestRunSuite before = withId(new TestRunSuite(90L, suite(10L, "앱", 0), 0), 900L);
        before.assignOwner("IOS", 1L);
        before.replace(2L, 3L, "DONE", "FAIL", "결함 2건", java.time.LocalDate.now(), java.time.LocalDate.now(), null);
        updateInProject(5L, 1L);
        updateInProject(4L, 1L);
        stubNewRun();
        when(runRepository.findById(90L)).thenReturn(Optional.of(withId(new TestRun(4L, "1차"), 90L)));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(90L)).thenReturn(List.of(before));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.<Object[]>of(new Object[] {900L, "IOS"}));
        when(caseRepository.findByIdIn(any())).thenReturn(List.of(testCase(1L, 10L), testCase(2L, 20L)));
        when(suiteRepository.findAllById(any())).thenReturn(List.of(suite(10L, "앱", 0), suite(20L, "새 시나리오", 1)));

        service.createRun(5L, itemsRequest(90L, 1L, 2L), 7L);

        ArgumentCaptor<TestRunSuite> captor = ArgumentCaptor.forClass(TestRunSuite.class);
        org.mockito.Mockito.verify(runSuiteRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        TestRunSuite carried = captor.getAllValues().get(0);
        assertThat(carried.getOwners()).isEqualTo(java.util.Map.of("IOS", 1L));
        assertThat(List.of(carried.getOwnerSubId(), carried.getReviewerId())).containsExactly(2L, 3L);
        assertThat(carried.getStatus()).isEqualTo("NOT_STARTED");
        assertThat(carried.getResult()).isEqualTo("PENDING");
        assertThat(carried.getNote()).isNull();
        assertThat(carried.getStartedAt()).isNull();
        assertThat(carried.getCompletedAt()).isNull();
        assertThat(captor.getAllValues().get(1).getOwners()).isEmpty();
        // 이어받은 값이 그대로 "바꾸기 전" 이라 알림 대상이 없다
        assertThat(pickedChanges()).allSatisfy(c -> assertThat(c.before()).isEqualTo(TestAssignmentService.Assignees.of(c.suite())));
    }

    @Test
    void 이전_런에_없던_OS는_담당자가_모든_OS에서_같을_때만_이어받고_고른_값이_우선한다() {
        TestRunSuite same = withId(new TestRunSuite(90L, suite(10L, "같은 사람", 0), 0), 900L);
        same.assignOwner("ANDROID", 1L);
        same.assignOwner("IOS", 1L);
        TestRunSuite split = withId(new TestRunSuite(90L, suite(20L, "나눠 맡음", 1), 1), 901L);
        split.assignOwner("ANDROID", 1L);
        split.assignOwner("IOS", 2L);
        updateInProject(5L, 1L);
        updateInProject(4L, 1L);
        stubNewRun();
        when(memberRepository.existsById(3L)).thenReturn(true);
        when(runRepository.findById(90L)).thenReturn(Optional.of(withId(new TestRun(4L, "1차"), 90L)));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(90L)).thenReturn(List.of(same, split));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.of(new Object[] {900L, "ANDROID"},
            new Object[] {900L, "IOS"}, new Object[] {901L, "ANDROID"}, new Object[] {901L, "IOS"}));
        when(caseRepository.findByIdIn(any())).thenReturn(List.of(testCase(1L, 10L), testCase(2L, 20L)));
        when(suiteRepository.findAllById(any())).thenReturn(List.of(suite(10L, "같은 사람", 0), suite(20L, "나눠 맡음", 1)));
        List<String> os = List.of("PC", "ANDROID", "IOS");

        service.createRun(5L, new TestingDto.RunCreateRequest("2차", null, null,
            List.of(new TestingDto.RunItemRequest(1L, os), new TestingDto.RunItemRequest(2L, os)), 90L,
            List.of(new TestingDto.RunOwnerRequest(10L, "IOS", 3L), new TestingDto.RunOwnerRequest(20L, "ANDROID", 0L)),
            List.of(20L)), 7L);

        var changes = pickedChanges();
        assertThat(changes).extracting(c -> c.suite().getSuiteId()).containsExactly(20L, 10L); // 요청 순서, 나머지는 뒤
        assertThat(changes).extracting(c -> c.suite().getSortOrder()).containsExactly(0, 1);
        assertThat(changes.get(0).suite().getOwners()).isEqualTo(java.util.Map.of("IOS", 2L));
        assertThat(changes.get(1).suite().getOwners()).isEqualTo(java.util.Map.of("PC", 1L, "ANDROID", 1L, "IOS", 3L));
        assertThat(changes.get(1).before().owners()).isEqualTo(java.util.Map.of("PC", 1L, "ANDROID", 1L, "IOS", 1L));
    }

    @Test
    void 런에_없는_시나리오나_OS의_담당자와_잘못된_순서는_400() {
        updateInProject(5L, 1L);
        when(caseRepository.findByIdIn(any())).thenReturn(List.of(testCase(1L, 10L)));
        var items = List.of(new TestingDto.RunItemRequest(1L, List.of("IOS")));
        for (var owner : List.of(new TestingDto.RunOwnerRequest(10L, "PC", 1L), new TestingDto.RunOwnerRequest(99L, "IOS", 1L),
                new TestingDto.RunOwnerRequest(10L, null, 1L), new TestingDto.RunOwnerRequest(10L, "TV", 1L),
                new TestingDto.RunOwnerRequest(10L, "IOS", 99L))) {
            assertBadRequest(new TestingDto.RunCreateRequest("x", null, null, items, null, List.of(owner), null));
        }
        assertBadRequest(new TestingDto.RunCreateRequest("x", null, null, items, null, null, List.of(10L, 10L)));
        assertBadRequest(new TestingDto.RunCreateRequest("x", null, null, items, null, null, List.of(99L)));
        org.mockito.Mockito.verify(runRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void 시나리오_저장은_owners_로_OS별_교체_ownerMainId_로_전체_지정_둘_다_없으면_그대로다() {
        TestRunSuite rs = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 1L);
        rs.assignOwner("ANDROID", 1L);
        rs.assignOwner("IOS", 2L);
        when(runSuiteRepository.findById(1L)).thenReturn(Optional.of(rs));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.of(new Object[] {1L, "IOS"}, new Object[] {1L, "ANDROID"}));
        when(memberRepository.existsById(3L)).thenReturn(true);

        TestingDto.RunSuiteResponse kept = service.updateRunSuite(1L, suiteUpdate(null, null), 7L);
        assertThat(kept.ownerMainId()).isNull();
        assertThat(kept.owners()).containsExactly(new TestingDto.SuiteOwner("ANDROID", 1L), new TestingDto.SuiteOwner("IOS", 2L));

        assertThat(service.updateRunSuite(1L, suiteUpdate(3L, null), 7L).ownerMainId()).isEqualTo(3L);

        service.updateRunSuite(1L, suiteUpdate(null, List.of(new TestingDto.SuiteOwner("IOS", 3L))), 7L);
        assertThat(rs.getOwners()).isEqualTo(java.util.Map.of("IOS", 3L));

        assertStatus(400, () -> service.updateRunSuite(1L, suiteUpdate(null, List.of(new TestingDto.SuiteOwner("PC", 3L))), 7L));
        assertStatus(400, () -> service.updateRunSuite(1L, suiteUpdate(null, List.of(new TestingDto.SuiteOwner("IOS", 99L))), 7L));
    }

    @Test
    void 런_목록은_OS별_집계와_담당자가_빠진_시나리오_수를_준다() {
        TestRunSuite full = withId(new TestRunSuite(100L, suite(10L, "진입", 0), 0), 1L);
        full.assignOwner("ANDROID", 1L);
        full.assignOwner("IOS", 2L);
        TestRunSuite partial = withId(new TestRunSuite(100L, suite(20L, "결제", 1), 1), 2L);
        partial.assignOwner("ANDROID", 1L);
        when(runRepository.findByUpdateIdOrderByIdDesc(5L)).thenReturn(List.of(
            withId(new TestRun(5L, "1차"), 100L), withId(new TestRun(5L, "공통만"), 200L)));
        when(runSuiteRepository.findByRunIdInOrderBySortOrderAscIdAsc(any())).thenReturn(List.of(full, partial));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.of(new Object[] {1L, "IOS"},
            new Object[] {1L, "ANDROID"}, new Object[] {2L, "IOS"}, new Object[] {2L, "ANDROID"}));
        when(runCaseRepository.countResultsByRunIds(any())).thenReturn(List.of(
            new Object[] {100L, "IOS", "FAIL", 1L}, new Object[] {100L, "IOS", "PENDING", 1L},
            new Object[] {100L, "ANDROID", "PASS", 2L}, new Object[] {200L, null, "PASS", 4L}));

        List<TestingDto.RunResponse> runs = service.listRunsByUpdate(5L);

        TestingDto.RunResponse first = runs.getFirst();
        assertThat(first.ownerMainIds()).containsExactly(1L, 2L);
        assertThat(first.unassignedSuites()).isEqualTo(1);
        assertThat(first.stats().total()).isEqualTo(4);
        assertThat(first.platformStats()).containsExactly(
            new TestingDto.PlatformStats("ANDROID", new TestingDto.RunStats(2, 2, 0, 0, 0, 0, 0, 0)),
            new TestingDto.PlatformStats("IOS", new TestingDto.RunStats(2, 0, 1, 0, 0, 0, 0, 1)));
        assertThat(runs.get(1).stats().pass()).isEqualTo(4);
        assertThat(runs.get(1).platformStats()).isEmpty();
    }

    @Test
    void 런_생성_요청이_잘못되면_400_이고_런을_만들지_않는다() {
        updateInProject(5L, 1L);
        updateInProject(6L, 2L);
        TestCase other = new TestCase(2L, null, "남의 케이스", null, "[]", "P1", TestCase.Origin.MANUAL, null);
        when(caseRepository.findByIdIn(List.of(1L))).thenReturn(List.of(testCase(1L, null)));
        when(caseRepository.findByIdIn(List.of(1L, 9L))).thenReturn(List.of(testCase(1L, null), withId(other, 9L)));
        when(runRepository.findById(90L)).thenReturn(Optional.of(withId(new TestRun(6L, "다른 프로젝트"), 90L)));
        TestingDto.RunItemRequest one = new TestingDto.RunItemRequest(1L, List.of("IOS"));

        assertBadRequest(itemsRequest(null, 1L, 9L)); // 다른 프로젝트의 케이스
        assertBadRequest(new TestingDto.RunCreateRequest("x", List.of(1L, 9L), null));
        assertBadRequest(itemsRequest(90L, 1L)); // 다른 프로젝트의 런
        assertBadRequest(itemsRequest(null, 1L, 1L)); // 중복
        assertBadRequest(new TestingDto.RunCreateRequest("x", List.of(1L), null, List.of(one), null, null, null)); // 두 형식
        assertBadRequest(new TestingDto.RunCreateRequest("x", null, List.of("IOS"), List.of(one), null, null, null));
        assertBadRequest(new TestingDto.RunCreateRequest("x", null, null)); // 둘 다 없음
        assertBadRequest(new TestingDto.RunCreateRequest("x", null, null,
            List.of(new TestingDto.RunItemRequest(1L, List.of("TV"))), null, null, null));
        assertBadRequest(itemsRequest(null, 404L)); // 남는 케이스가 없음
        org.mockito.Mockito.verify(runRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void 종료된_런의_결과와_시나리오_정보는_409_이고_다시_열면_고칠_수_있다() {
        TestRun run = withId(new TestRun(5L, "1차"), 100L);
        run.setClosed(true);
        TestRunCase item = new TestRunCase(100L, testCase(1L, null), 0, "IOS");
        TestRunSuite rs = new TestRunSuite(100L, suite(10L, "진입", 0), 0);
        when(runRepository.findById(100L)).thenReturn(Optional.of(run));
        when(runCaseRepository.findForUpdateById(9L)).thenReturn(Optional.of(item));
        when(runSuiteRepository.findById(1L)).thenReturn(Optional.of(rs));
        TestingDto.RunCaseUpdateRequest pass = new TestingDto.RunCaseUpdateRequest("PASS", null, null);

        assertStatus(409, () -> service.updateRunCase(9L, pass, 7L));
        assertStatus(409, () -> service.updateRunSuite(1L, new TestingDto.RunSuiteUpdateRequest(
            1L, null, null, "DONE", "PASS", null, null, null, null, null), 7L));
        assertThat(item.getResult()).isEqualTo("PENDING");
        assertThat(rs.getStatus()).isEqualTo("NOT_STARTED");

        run.setClosed(false);
        service.updateRunCase(9L, pass, 7L);
        assertThat(item.getResult()).isEqualTo("PASS");
    }

    /* ─── 흐름 분기 ─── */

    private static final List<String> APP = List.of("ANDROID", "IOS");
    private static final Long KIM = 1L;
    private static final Long LEE = 2L;

    private static TestingDto.RunFlowScenario flowRow(Long suiteId, String node, String key, String label) {
        return new TestingDto.RunFlowScenario(suiteId, node, key, label);
    }

    /** 시나리오 10(TC 1) → 20(TC 2) → 30(TC 3), OS 는 Android·iOS */
    private static TestingDto.RunCreateRequest flowRequest(Long ownersFrom, List<TestingDto.RunOwnerRequest> owners,
                                                           List<Long> suiteOrder, TestingDto.RunFlowScenario... scenarios) {
        tools.jackson.databind.JsonNode graph = new tools.jackson.databind.ObjectMapper().readTree("{\"nodes\":[],\"edges\":[]}");
        return new TestingDto.RunCreateRequest("2차", null, null,
            List.of(1L, 2L, 3L).stream().map(id -> new TestingDto.RunItemRequest(id, APP)).toList(),
            ownersFrom, owners, suiteOrder, new TestingDto.RunFlowRequest(graph, List.of(scenarios)));
    }

    private void stubFlowCases() {
        updateInProject(5L, 1L);
        when(caseRepository.findByIdIn(any())).thenReturn(List.of(testCase(1L, 10L), testCase(2L, 20L), testCase(3L, 30L)));
    }

    private void stubFlowRun() {
        stubFlowCases();
        stubNewRun();
        when(suiteRepository.findAllById(any())).thenReturn(List.of(suite(10L, "로그인", 0), suite(20L, "카드 결제", 1), suite(30L, "주문 확인", 2)));
    }

    private TestRunSuite pickedSuite(String branchKey) {
        return pickedChanges().stream().map(TestAssignmentService.Change::suite)
            .filter(s -> s.getSuiteId() == 30L && s.getBranchKey().equals(branchKey)).findFirst().orElseThrow();
    }

    @Test
    void 흐름_케이스마다_런_시나리오와_항목을_만든다() {
        stubFlowRun();

        service.createRun(5L, flowRequest(null, null, null, flowRow(10L, "n1", "", null), flowRow(20L, "n2", "", "일반"),
            flowRow(30L, "n3", "f1:b1", "일반"), flowRow(30L, "n3", "f1:b2", "기업")), 7L);

        assertThat(pickedChanges()).extracting(TestAssignmentService.Change::suite)
            .extracting(TestRunSuite::getSuiteId, TestRunSuite::getSortOrder, TestRunSuite::getFlowNode, TestRunSuite::getBranchKey, TestRunSuite::getBranchLabel)
            .containsExactly(tuple(10L, 0, "n1", "", null), tuple(20L, 1, "n2", "", "일반"),
                tuple(30L, 2, "n3", "f1:b1", "일반"), tuple(30L, 3, "n3", "f1:b2", "기업"));
        assertThat(savedRunCases()).filteredOn(c -> c.getCaseId() == 3L)
            .extracting(TestRunCase::getRunSuiteId, TestRunCase::getPlatform)
            .containsExactly(tuple(503L, "ANDROID"), tuple(503L, "IOS"), tuple(504L, "ANDROID"), tuple(504L, "IOS"));
        ArgumentCaptor<TestRun> run = ArgumentCaptor.forClass(TestRun.class);
        org.mockito.Mockito.verify(runRepository).save(run.capture());
        assertThat(run.getValue().getFlowJson()).isEqualTo("{\"nodes\":[],\"edges\":[]}");
    }

    @Test
    void 흐름_담당자는_케이스를_적으면_그_케이스에만_아니면_모든_케이스에_지정한다() {
        stubFlowRun();
        when(memberRepository.existsById(any())).thenReturn(true);

        service.createRun(5L, flowRequest(null, List.of(new TestingDto.RunOwnerRequest(30L, "ANDROID", LEE, "f1:b2"),
                new TestingDto.RunOwnerRequest(30L, "ANDROID", KIM)), null,
            flowRow(10L, "n1", "", null), flowRow(20L, "n2", "", null),
            flowRow(30L, "n3", "f1:b1", "일반"), flowRow(30L, "n3", "f1:b2", "기업")), 7L);

        assertThat(pickedSuite("f1:b1").getOwners()).isEqualTo(java.util.Map.of("ANDROID", KIM));
        assertThat(pickedSuite("f1:b2").getOwners()).isEqualTo(java.util.Map.of("ANDROID", LEE));
    }

    @Test
    void 흐름_담당자는_같은_케이스에서_이어받고_새_케이스는_모두_같은_사람일_때만_이어받는다() {
        TestRunSuite normal = withId(new TestRunSuite(90L, suite(30L, "주문 확인", 2), 2), 900L);
        normal.placeInFlow("n3", "f1:b1", "일반");
        normal.assignOwner("ANDROID", KIM);
        normal.assignOwner("IOS", KIM);
        normal.assign(LEE, 3L);
        TestRunSuite corp = withId(new TestRunSuite(90L, suite(30L, "주문 확인", 2), 3), 901L);
        corp.placeInFlow("n3", "f1:b2", "기업");
        corp.assignOwner("ANDROID", LEE);
        corp.assignOwner("IOS", KIM);
        corp.assign(null, 3L);
        stubFlowRun();
        updateInProject(4L, 1L);
        when(runRepository.findById(90L)).thenReturn(Optional.of(withId(new TestRun(4L, "1차"), 90L)));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(90L)).thenReturn(List.of(normal, corp));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.of(new Object[] {900L, "ANDROID"},
            new Object[] {900L, "IOS"}, new Object[] {901L, "ANDROID"}, new Object[] {901L, "IOS"}));

        service.createRun(5L, flowRequest(90L, null, null, flowRow(10L, "n1", "", null), flowRow(20L, "n2", "", null),
            flowRow(30L, "n3", "f1:b2", "기업"), flowRow(30L, "n3", "f1:b9", "새 유형")), 7L);

        TestRunSuite same = pickedSuite("f1:b2");
        assertThat(same.getOwners()).isEqualTo(java.util.Map.of("ANDROID", LEE, "IOS", KIM));
        assertThat(same.getOwnerSubId()).isNull();
        TestRunSuite added = pickedSuite("f1:b9");
        assertThat(added.getOwners()).isEqualTo(java.util.Map.of("IOS", KIM)); // Android 는 케이스마다 달랐다
        assertThat(added.getOwnerSubId()).isNull();
        assertThat(added.getReviewerId()).isEqualTo(3L);
    }

    @Test
    void 흐름이_고른_시나리오와_맞지_않으면_400() {
        stubFlowCases();
        var login = flowRow(10L, "n1", "", null);
        var card = flowRow(20L, "n2", "", null);
        var order = flowRow(30L, "n3", "f1:b1", "일반");

        assertBadRequest(flowRequest(null, null, null, login, card)); // 고른 시나리오가 빠짐
        assertBadRequest(flowRequest(null, null, null, login, card, order, flowRow(99L, "n4", "", null)));
        assertBadRequest(flowRequest(null, null, null, login, card, order, order));
        assertBadRequest(flowRequest(null, null, List.of(10L), login, card, order)); // 순서는 흐름이 정한다
        assertBadRequest(flowRequest(null, List.of(new TestingDto.RunOwnerRequest(30L, "IOS", 0L, "f1:b7")), null, login, card, order));
        var tooMany = java.util.stream.Stream.concat(java.util.stream.Stream.of(login, card),
            java.util.stream.IntStream.rangeClosed(1, 21).mapToObj(i -> flowRow(30L, "n3", "f1:b" + i, "케이스 " + i)));
        assertBadRequest(flowRequest(null, null, null, tooMany.toArray(TestingDto.RunFlowScenario[]::new)));
        org.mockito.Mockito.verify(runRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void 런_복제는_흐름과_케이스를_가져간다() {
        TestRun src = withId(new TestRun(5L, "1차"), 100L);
        src.drawFlow("{\"nodes\":[1]}");
        TestRunSuite corp = withId(new TestRunSuite(100L, suite(30L, "주문 확인", 2), 0), 7L);
        corp.placeInFlow("n3", "f1:b2", "기업");
        when(runRepository.findById(100L)).thenReturn(Optional.of(src));
        AtomicLong ids = new AtomicLong(199);
        java.util.concurrent.atomic.AtomicReference<TestRun> saved = new java.util.concurrent.atomic.AtomicReference<>();
        when(runRepository.save(any())).thenAnswer(inv -> {
            saved.set(withId(inv.getArgument(0), ids.incrementAndGet()));
            return saved.get();
        });
        when(runRepository.findById(200L)).thenAnswer(inv -> Optional.of(saved.get()));
        when(runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(any())).thenReturn(List.of(corp));
        ArgumentCaptor<TestRunSuite> copy = ArgumentCaptor.forClass(TestRunSuite.class);
        when(runSuiteRepository.save(copy.capture())).thenAnswer(inv -> withId(inv.getArgument(0), 70L));

        TestingDto.RunDetailResponse out = service.duplicateRun(100L, null, false);

        assertThat(out.flow().get("nodes").size()).isEqualTo(1);
        assertThat(copy.getValue()).extracting(TestRunSuite::getFlowNode, TestRunSuite::getBranchKey, TestRunSuite::getBranchLabel)
            .containsExactly("n3", "f1:b2", "기업");
        assertThat(out.suites().getFirst()).extracting(TestingDto.RunSuiteResponse::flowNode, TestingDto.RunSuiteResponse::branchKey,
            TestingDto.RunSuiteResponse::branchLabel).containsExactly("n3", "f1:b2", "기업");
        // 업데이트 복제가 쓰는 복사도 같은 흐름을 가져간다
        assertThat(TestRun.copyOf(src, 9L, true).getFlowJson()).isEqualTo("{\"nodes\":[1]}");
    }

    @Test
    void 케이스_수행_이력에는_흐름의_케이스_이름이_나온다() {
        TestCase tc = testCase(3L, 30L);
        TestRunSuite corp = withId(new TestRunSuite(100L, suite(30L, "주문 확인", 2), 0), 7L);
        corp.placeInFlow("n3", "f1:b2", "기업");
        when(caseRepository.findById(3L)).thenReturn(Optional.of(tc));
        when(runCaseRepository.findByCaseIdIn(List.of(3L))).thenReturn(List.of(
            withId(new TestRunCase(100L, 7L, tc, 0, "IOS"), 11L), withId(new TestRunCase(100L, tc, 1, "IOS"), 12L)));
        when(runRepository.findAllById(any())).thenReturn(List.of(withId(new TestRun(5L, "1차"), 100L)));
        when(runSuiteRepository.findAllById(any())).thenReturn(List.of(corp));

        assertThat(service.listCaseRuns(3L).getFirst().items())
            .extracting(TestingDto.CaseRunItem::branchLabel).containsExactly("기업", null);
    }

    private static TestingDto.RunSuiteUpdateRequest suiteUpdate(Long ownerMainId, List<TestingDto.SuiteOwner> owners) {
        return new TestingDto.RunSuiteUpdateRequest(ownerMainId, null, null, "IN_PROGRESS", "PENDING", null, null, null, null, owners);
    }

    /** 런을 만들면서 알림 판단에 넘긴 시나리오들 */
    private List<TestAssignmentService.Change> pickedChanges() {
        ArgumentCaptor<List<TestAssignmentService.Change>> captor = ArgumentCaptor.captor();
        org.mockito.Mockito.verify(assignments).publishNewlyAssigned(any(), captor.capture(), any());
        return captor.getValue();
    }

    private void updateInProject(Long updateId, Long projectId) {
        Project project = org.mockito.Mockito.mock(Project.class);
        when(project.getId()).thenReturn(projectId);
        ProjectUpdate update = org.mockito.Mockito.mock(ProjectUpdate.class);
        when(update.getProject()).thenReturn(project);
        when(updateRepository.findById(updateId)).thenReturn(Optional.of(update));
    }

    /** 새 런은 100, 런 시나리오는 501 부터 */
    private void stubNewRun() {
        when(runRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 100L));
        when(runRepository.findById(100L)).thenReturn(Optional.of(withId(new TestRun(5L, "2차"), 100L)));
        AtomicLong ids = new AtomicLong(500);
        when(runSuiteRepository.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), ids.incrementAndGet()));
    }

    private List<TestRunCase> savedRunCases() {
        org.mockito.Mockito.verify(runCaseRepository).saveAll(runCasesCaptor.capture());
        return runCasesCaptor.getValue();
    }

    private static TestingDto.RunCreateRequest itemsRequest(Long ownersFromRunId, Long... caseIds) {
        return new TestingDto.RunCreateRequest("x", null, null, java.util.Arrays.stream(caseIds)
            .map(id -> new TestingDto.RunItemRequest(id, List.of("IOS"))).toList(), ownersFromRunId, null, null);
    }

    private void assertBadRequest(TestingDto.RunCreateRequest req) {
        assertStatus(400, () -> service.createRun(5L, req, 7L));
    }

    private static void assertStatus(int status, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus().value()).isEqualTo(status));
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

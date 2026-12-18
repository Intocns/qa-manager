package com.qamanager.testing;

import com.qamanager.common.ApiException;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.project.Project;
import com.qamanager.project.ProjectStatus;
import com.qamanager.projectupdate.ProjectUpdate;
import com.qamanager.projectupdate.ProjectUpdateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestAssignmentServiceTest {

    private static final long ME = 7L;
    private static final long KIM = 11L;
    private static final long LEE = 12L;

    @Mock TestRunRepository runRepository;
    @Mock TestRunSuiteRepository runSuiteRepository;
    @Mock TestRunCaseRepository runCaseRepository;
    @Mock ProjectUpdateRepository updateRepository;
    @Mock TeamMemberRepository memberRepository;
    @Mock ApplicationEventPublisher events;
    @InjectMocks TestAssignmentService service;

    private TestRun run;

    @BeforeEach
    void setUp() {
        Project project = withId(new Project("쇼핑몰", null, ProjectStatus.values()[0]), 1L);
        ProjectUpdate update = withId(new ProjectUpdate(project, "1.2.1", "개선", null,
            com.qamanager.projectupdate.UpdateStatus.values()[0], 0), 5L);
        run = withId(new TestRun(5L, "1.2.1 테스트"), 100L);
        lenient().when(runRepository.findById(100L)).thenReturn(Optional.of(run));
        lenient().when(runRepository.findAllById(any())).thenReturn(List.of(run));
        lenient().when(updateRepository.findById(5L)).thenReturn(Optional.of(update));
        lenient().when(updateRepository.findAllById(any())).thenReturn(List.of(update));
        lenient().when(memberRepository.existsById(any())).thenAnswer(i -> i.<Long>getArgument(0) < 50);
    }

    /* ── 일괄 지정 ── */

    @Test
    void 보내지_않은_역할과_상태_비고는_그대로_두고_0은_해제한다() {
        TestRunSuite s = suite(1L, "앱 로그인", KIM, LEE, ME);
        s.replace(LEE, ME, "IN_PROGRESS", "PENDING", "메모", null, null, null);
        when(runSuiteRepository.findAllById(List.of(1L))).thenReturn(List.of(s));

        service.assign(100L, new TestingDto.AssigneesUpdateRequest(List.of(1L, 1L), null, 0L, LEE, null), ME);

        assertThat(s.getOwners()).containsEntry("IOS", KIM).hasSize(3);
        assertThat(s.getOwnerSubId()).isNull();
        assertThat(s.getReviewerId()).isEqualTo(LEE);
        assertThat(s.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(s.getNote()).isEqualTo("메모");
    }

    @Test
    void 다른_런의_시나리오나_없는_멤버는_400_종료된_런은_409() {
        TestRunSuite other = withId(new TestRunSuite(999L, withId(new TestSuite(1L, "다른 런", 0), 3L), 0), 2L);
        lenient().when(runSuiteRepository.findAllById(List.of(2L))).thenReturn(List.of(other));
        lenient().when(runSuiteRepository.findAllById(List.of(3L))).thenReturn(List.of());

        assertStatus(400, new TestingDto.AssigneesUpdateRequest(List.of(2L), KIM, null, null, null));
        assertStatus(400, new TestingDto.AssigneesUpdateRequest(List.of(3L), KIM, null, null, null));
        assertStatus(400, new TestingDto.AssigneesUpdateRequest(List.of(2L), 99L, null, null, null));
        assertStatus(400, new TestingDto.AssigneesUpdateRequest(List.of(2L), null, null, null, null));
        ReflectionTestUtils.setField(run, "closedAt", java.time.LocalDateTime.now());
        assertStatus(409, new TestingDto.AssigneesUpdateRequest(List.of(2L), KIM, null, null, null));
        assertThat(other.getOwners()).isEmpty();
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void OS마다_다른_담당자를_한_번에_지정하고_그_OS가_없는_시나리오는_건너뛴다() {
        TestRunSuite app = suite(1L, "앱 로그인", null, null, null);
        app.assignOwner("ANDROID", KIM);
        TestRunSuite web = suite(2L, "관리자 웹", null, null, null);
        when(runSuiteRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(app, web));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.of(
            new Object[] {1L, "IOS"}, new Object[] {1L, "ANDROID"}, new Object[] {2L, "PC"}));

        var out = service.assign(100L, new TestingDto.AssigneesUpdateRequest(List.of(1L, 2L), null, null, null,
            List.of(new TestingDto.SuiteOwner("IOS", KIM), new TestingDto.SuiteOwner("ANDROID", 0L))), ME);

        assertThat(app.getOwners()).isEqualTo(Map.of("IOS", KIM));
        assertThat(web.getOwners()).isEmpty();
        assertThat(out.getFirst().owners()).containsExactly(
            new TestingDto.SuiteOwner("ANDROID", null), new TestingDto.SuiteOwner("IOS", KIM));
        ArgumentCaptor<TestAssignmentService.TestRunAssignedEvent> captor =
            ArgumentCaptor.forClass(TestAssignmentService.TestRunAssignedEvent.class);
        verify(events).publishEvent(captor.capture()); // Android 를 이미 맡고 있었어도 iOS 를 새로 맡으면 알린다
        assertThat(captor.getValue().assignedByMember().get(KIM).suiteNames()).containsExactly("앱 로그인 (iOS)");

        assertStatus(400, new TestingDto.AssigneesUpdateRequest(List.of(1L), null, null, null,
            List.of(new TestingDto.SuiteOwner("TV", KIM))));
        assertStatus(400, new TestingDto.AssigneesUpdateRequest(List.of(1L), null, null, null,
            List.of(new TestingDto.SuiteOwner("IOS", 99L))));
    }

    /* ── 알림 ── */

    @Test
    void 케이스별로_나뉜_시나리오는_알림과_할_일에_케이스_이름이_나온다() {
        TestRunSuite corp = suite(1L, "주문 확인", null, null, null);
        corp.placeInFlow("n3", "f1:b2", "기업");
        when(runSuiteRepository.findAllById(List.of(1L))).thenReturn(List.of(corp));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.<Object[]>of(new Object[] {1L, "IOS"}));

        service.assign(100L, new TestingDto.AssigneesUpdateRequest(List.of(1L), KIM, null, ME, null), LEE);

        ArgumentCaptor<TestAssignmentService.TestRunAssignedEvent> captor =
            ArgumentCaptor.forClass(TestAssignmentService.TestRunAssignedEvent.class);
        verify(events).publishEvent(captor.capture());
        assertThat(captor.getValue().assignedByMember().get(KIM).suiteNames()).containsExactly("주문 확인 · 기업 (iOS)");

        when(runSuiteRepository.findOpenByMember(ME)).thenReturn(List.of(corp));
        when(runCaseRepository.countBySuitePlatformResult(any())).thenReturn(List.of(count(1, "IOS", "PASS", 1)));
        TestingDto.TodoResponse todo = service.myTodos(ME).getFirst();
        assertThat(todo.suiteName()).isEqualTo("주문 확인");
        assertThat(todo.branchLabel()).isEqualTo("기업");
    }

    @Test
    void 여러_시나리오를_맡기면_사람마다_하나로_묶고_본인은_뺀다() {
        TestRunSuite a = suite(1L, "앱 로그인", null, null, null);
        TestRunSuite b = suite(2L, "결제", KIM, null, null); // 이미 담당자
        TestRunSuite c = suite(3L, "회원 가입", null, null, null);
        when(runSuiteRepository.findAllById(List.of(1L, 2L, 3L))).thenReturn(List.of(a, b, c));
        when(runCaseRepository.findPlatformsBySuites(any())).thenReturn(List.of(
            new Object[] {1L, "IOS"}, new Object[] {1L, "ANDROID"}, new Object[] {2L, "IOS"}, new Object[] {3L, null}));

        service.assign(100L, new TestingDto.AssigneesUpdateRequest(List.of(1L, 2L, 3L), KIM, ME, KIM, null), ME);

        ArgumentCaptor<TestAssignmentService.TestRunAssignedEvent> captor =
            ArgumentCaptor.forClass(TestAssignmentService.TestRunAssignedEvent.class);
        verify(events).publishEvent(captor.capture());
        var ev = captor.getValue();
        assertThat(ev.projectId()).isEqualTo(1L);
        assertThat(ev.runName()).isEqualTo("1.2.1 테스트");
        assertThat(ev.assignedByMember()).containsOnlyKeys(KIM);
        assertThat(ev.assignedByMember().get(KIM))
            .isEqualTo(new TestAssignmentService.Assigned(List.of("앱 로그인 (Android·iOS)", "결제", "회원 가입"), true, true));
    }

    @Test
    void 담당자가_그대로거나_정과_부만_바꾸면_알리지_않는다() {
        TestRunSuite s = suite(1L, "앱 로그인", LEE, KIM, ME);
        service.publishNewlyAssigned(run, List.of(
            new TestAssignmentService.Change(s, new TestAssignmentService.Assignees(Map.of("PC", KIM, "ANDROID", KIM, "IOS", KIM), LEE, ME))), 1L);
        verify(events, never()).publishEvent(any(Object.class));
    }

    /* ── 할 일 ── */

    @Test
    void 역할마다_할_일이_있을_때만_순서대로_보인다() {
        TestRunSuite notStarted = suite(1L, "결제", ME, null, null);
        TestRunSuite sub = suite(2L, "검색", KIM, ME, null);
        TestRunSuite review = suite(3L, "회원 가입", KIM, null, ME);
        TestRunSuite inProgress = suite(4L, "앱 로그인", ME, null, null);
        TestRunSuite done = suite(5L, "알림", ME, null, null);
        TestRunSuite notReady = suite(6L, "설정", KIM, null, ME);
        TestRunSuite reviewed = suite(7L, "리뷰", KIM, null, ME);
        reviewed.replace(null, ME, "DONE", "PASS", null, null, null, null);
        TestRunSuite empty = suite(8L, "빈 시나리오", null, null, ME);
        when(runSuiteRepository.findOpenByMember(ME)).thenReturn(
            List.of(notStarted, sub, review, inProgress, done, notReady, reviewed, empty));
        when(runCaseRepository.countBySuitePlatformResult(any())).thenReturn(List.of(
            count(1, "PC", "PENDING", 8), count(2, null, "PENDING", 1),
            count(3, "IOS", "PASS", 3), count(3, "IOS", "FAIL", 2),
            count(4, "ANDROID", "PENDING", 2), count(4, "IOS", "PENDING", 3), count(4, "IOS", "FAIL", 1), count(4, "IOS", "PASS", 14),
            count(5, "PC", "PASS", 4), count(6, "PC", "PENDING", 1), count(7, "PC", "PASS", 1)));
        when(runCaseRepository.findPendingIdsBySuites(any())).thenReturn(List.of(
            pending(4L, 41L, "IOS", "PENDING", "PENDING"), pending(4L, 42L, "IOS", "PENDING", "PENDING"), pending(1L, 10L, "PC", "PENDING", "PENDING")));

        List<TestingDto.TodoResponse> out = service.myTodos(ME);

        assertThat(out).extracting(TestingDto.TodoResponse::suiteName)
            .containsExactly("앱 로그인", "결제", "회원 가입", "검색");
        assertThat(out).extracting(TestingDto.TodoResponse::role)
            .containsExactly("OWNER_MAIN", "OWNER_MAIN", "REVIEWER", "OWNER_SUB");
        TestingDto.TodoResponse first = out.getFirst();
        assertThat(first.nextRunCaseId()).isEqualTo(41L);
        assertThat(first.total()).isEqualTo(20);
        assertThat(first.executed()).isEqualTo(15);
        assertThat(first.fail()).isEqualTo(1);
        assertThat(first.remaining()).containsExactly(
            new TestingDto.PlatformCount("ANDROID", 2), new TestingDto.PlatformCount("IOS", 3));
        assertThat(first.projectName()).isEqualTo("쇼핑몰");
        assertThat(out.get(2).nextRunCaseId()).isNull();
    }

    @Test
    void 담당자는_맡은_OS만_보고_마치면_빠지며_부담당자는_전체를_본다() {
        TestRunSuite ios = suite(1L, "iOS 담당", null, null, null);
        ios.assignOwner("ANDROID", KIM);
        ios.assignOwner("IOS", ME);
        TestRunSuite finished = suite(2L, "내 OS는 끝", null, null, ME);
        finished.assignOwner("ANDROID", KIM);
        finished.assignOwner("IOS", ME);
        TestRunSuite sub = suite(3L, "부담당", null, ME, null);
        when(runSuiteRepository.findOpenByMember(ME)).thenReturn(List.of(ios, finished, sub));
        when(runCaseRepository.countBySuitePlatformResult(any())).thenReturn(List.of(
            count(1, "ANDROID", "FAIL", 4), count(1, "IOS", "PASS", 1), count(1, "IOS", "PENDING", 2), count(1, "ANDROID", "PENDING", 3),
            count(2, "ANDROID", "PENDING", 1), count(2, "IOS", "PASS", 1),
            count(3, "ANDROID", "PENDING", 1), count(3, "IOS", "PENDING", 1)));
        when(runCaseRepository.findPendingIdsBySuites(any())).thenReturn(List.of(pending(1L, 10L, "ANDROID", "PENDING", "PENDING"),
            pending(1L, 11L, "IOS", "PENDING", "PENDING"), pending(3L, 30L, "ANDROID", "PENDING", "PENDING")));

        List<TestingDto.TodoResponse> out = service.myTodos(ME);

        assertThat(out).extracting(TestingDto.TodoResponse::suiteName).containsExactly("iOS 담당", "부담당");
        TestingDto.TodoResponse mine = out.getFirst();
        assertThat(List.of(mine.total(), mine.executed(), mine.fail(), mine.nextRunCaseId())).containsExactly(3L, 1L, 0L, 11L);
        assertThat(mine.remaining()).containsExactly(new TestingDto.PlatformCount("IOS", 2));
        assertThat(out.get(1).total()).isEqualTo(2);
        assertThat(out.get(1).nextRunCaseId()).isEqualTo(30L);
    }

    @Test
    void 부의_할_일은_정이_끝내도_자기_몫이_남으면_보이고_확인자는_부를_기다리지_않는다() {
        TestRunSuite subLeft = suite(1L, "정은 끝", KIM, ME, null);
        TestRunSuite subDone = suite(2L, "부는 끝", KIM, ME, null);
        TestRunSuite decided = suite(3L, "결과 확정", KIM, ME, null);
        decided.replace(ME, null, "IN_PROGRESS", "PASS", null, null, null, null);
        TestRunSuite closed = suite(4L, "상태 완료", KIM, ME, null);
        closed.replace(ME, null, "DONE", "PENDING", null, null, null, null);
        TestRunSuite mainLeft = suite(5L, "부가 먼저 실패", ME, KIM, null);
        TestRunSuite review = suite(6L, "부가 남은 확인", KIM, LEE, ME);
        TestRunSuite notReady = suite(7L, "정이 남은 확인", KIM, LEE, ME);
        TestRunSuite partly = suite(8L, "안드로이드는 정", null, ME, null);
        partly.assignOwner("ANDROID", ME);
        when(runSuiteRepository.findOpenByMember(ME)).thenReturn(
            List.of(subLeft, subDone, decided, closed, mainLeft, review, notReady, partly));
        when(runCaseRepository.countBySuitePlatformResult(any())).thenReturn(List.of(
            count(1, "PC", "PASS", "PENDING", 3), count(1, "PC", "PASS", "FAIL", 1),
            count(2, "PC", "PENDING", "PASS", 2), count(3, "PC", "PASS", "PENDING", 1), count(4, "PC", "PASS", "PENDING", 1),
            count(5, "PC", "PENDING", "FAIL", 1), count(6, "PC", "PASS", "PENDING", 2), count(6, "PC", "PASS", "FAIL", 1),
            count(7, "PC", "PENDING", "FAIL", 1),
            count(8, "ANDROID", "PASS", "PENDING", 4), count(8, "IOS", "PENDING", "PENDING", 2)));
        when(runCaseRepository.findPendingIdsBySuites(any())).thenReturn(List.of(
            pending(1, 10, "PC", "PASS", "PENDING"), pending(5, 50, "PC", "PENDING", "FAIL"),
            pending(6, 60, "PC", "PASS", "PENDING"),
            pending(8, 80, "ANDROID", "PASS", "PENDING"), pending(8, 81, "IOS", "PENDING", "PENDING")));

        Map<String, TestingDto.TodoResponse> out = new java.util.LinkedHashMap<>();
        service.myTodos(ME).forEach(t -> out.put(t.suiteName(), t));

        assertThat(out.keySet()).containsExactly("부가 먼저 실패", "부가 남은 확인", "정은 끝", "안드로이드는 정");
        TestingDto.TodoResponse sub = out.get("정은 끝");
        assertThat(List.of(sub.role(), sub.total(), sub.executed(), sub.fail(), sub.nextRunCaseId()))
            .containsExactly("OWNER_SUB", 4L, 1L, 1L, 10L);
        TestingDto.TodoResponse main = out.get("부가 먼저 실패");
        assertThat(List.of(main.role(), main.executed(), main.fail(), main.nextRunCaseId()))
            .containsExactly("OWNER_MAIN", 0L, 0L, 50L);
        TestingDto.TodoResponse reviewer = out.get("부가 남은 확인");
        assertThat(List.of(reviewer.role(), reviewer.executed(), reviewer.fail())).containsExactly("REVIEWER", 3L, 1L);
        assertThat(reviewer.nextRunCaseId()).isNull();
        TestingDto.TodoResponse os = out.get("안드로이드는 정"); // 정을 겸한 Android 는 부의 몫에서 뺀다
        assertThat(List.of(os.role(), os.total(), os.nextRunCaseId())).containsExactly("OWNER_SUB", 2L, 81L);
    }

    @Test
    void 역할이_겹치면_한_줄만_보이고_재테스트는_남은_항목이_없어도_보인다() {
        TestRunSuite all = suite(1L, "정이면서 확인자", ME, null, ME);
        TestRunSuite subReview = suite(2L, "부이면서 확인자", KIM, ME, ME);
        TestRunSuite retest = suite(3L, "재테스트", ME, null, null);
        retest.replace(null, null, "RETEST", "FAIL", null, null, null, null);
        when(runSuiteRepository.findOpenByMember(ME)).thenReturn(List.of(all, subReview, retest));
        when(runCaseRepository.countBySuitePlatformResult(any())).thenReturn(List.of(
            count(1, "PC", "PENDING", 1), count(2, "PC", "PASS", 1), count(3, "PC", "FAIL", 1)));
        when(runCaseRepository.findPendingIdsBySuites(any())).thenReturn(List.<Object[]>of(pending(1L, 10L, "PC", "PENDING", "PENDING")));

        List<TestingDto.TodoResponse> out = service.myTodos(ME);

        assertThat(out).extracting(TestingDto.TodoResponse::role)
            .containsExactly("OWNER_MAIN", "OWNER_MAIN", "REVIEWER");
        assertThat(out.getFirst().suiteName()).isEqualTo("재테스트");
    }

    private void assertStatus(int status, TestingDto.AssigneesUpdateRequest req) {
        assertThatThrownBy(() -> service.assign(100L, req, ME)).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getStatus().value()).isEqualTo(status));
    }

    private static TestRunSuite suite(Long id, String name, Long main, Long sub, Long reviewer) {
        TestRunSuite s = withId(new TestRunSuite(100L, withId(new TestSuite(1L, name, 0), id + 1000), id.intValue()), id);
        // OS별 항목이 없는 테스트에서는 담당자(정)를 모든 OS에 둔다
        if (main != null) for (String os : List.of("PC", "ANDROID", "IOS")) s.assignOwner(os, main);
        s.assign(sub, reviewer);
        return s;
    }

    private record Count(Long getRunSuiteId, String getPlatform, String getMainResult, String getSubResult, Long getCnt)
        implements TestRunCaseRepository.SuiteResultCount {
        @Override public String getResult() { return TestRunCase.combine(getMainResult, getSubResult); }
    }

    private static TestRunCaseRepository.SuiteResultCount count(long suiteId, String platform, String result, long n) {
        return count(suiteId, platform, result, "PENDING", n);
    }

    private static TestRunCaseRepository.SuiteResultCount count(long suiteId, String platform, String main, String sub, long n) {
        return new Count(suiteId, platform, main, sub, n);
    }

    /** 한 칸이라도 미수행인 항목 */
    private static Object[] pending(long suiteId, long id, String platform, String main, String sub) {
        return new Object[] {suiteId, id, platform, main, sub};
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}

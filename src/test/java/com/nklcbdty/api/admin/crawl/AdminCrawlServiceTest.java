package com.nklcbdty.api.admin.crawl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.nklcbdty.api.crawler.common.CompanyEnums;
import com.nklcbdty.api.crawler.run.CompanyCrawlRunner;
import com.nklcbdty.api.crawler.run.CrawlRunRecorder;
import com.nklcbdty.api.crawler.run.CrawlTrigger;

class AdminCrawlServiceTest {

    /** submit 된 작업을 쌓아 두고, 테스트가 원할 때 실행한다. */
    static class ManualExecutor extends AbstractExecutorService {
        final List<Runnable> tasks = new ArrayList<>();

        void runAll() {
            List<Runnable> copy = new ArrayList<>(tasks);
            tasks.clear();
            copy.forEach(Runnable::run);
        }

        @Override public void execute(Runnable command) { tasks.add(command); }
        @Override public void shutdown() { }
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    private final CompanyCrawlRunner runner = mock(CompanyCrawlRunner.class);
    private final CrawlRunRecorder recorder = mock(CrawlRunRecorder.class);
    private final ManualExecutor executor = new ManualExecutor();
    private AdminCrawlService service;

    @BeforeEach
    void setUp() {
        when(runner.supports(any())).thenAnswer(inv -> inv.getArgument(0) != null);
        when(runner.companies()).thenReturn(List.of(CompanyEnums.values()));
        service = new AdminCrawlService(runner, recorder, mock(JdbcTemplate.class), executor);
    }

    @Test
    void 대기_중인_회사는_다시_넣지_않는다() throws Exception {
        assertThat(service.enqueue("naver", "admin")).isTrue();
        assertThat(service.enqueue("NAVER", "admin")).isFalse();

        executor.runAll();
        verify(runner, times(1)).run(CompanyEnums.NAVER, CrawlTrigger.ADMIN, "admin");

        // 끝나면 다시 넣을 수 있다
        assertThat(service.enqueue("naver", "admin")).isTrue();
    }

    @Test
    void 크롤이_실패해도_대기열에서_빠진다() throws Exception {
        when(runner.run(any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        service.enqueue("kakao", null);
        executor.runAll();

        assertThat(service.status().companies())
            .filteredOn(c -> c.companyCd().equals("KAKAO"))
            .singleElement()
            .satisfies(c -> assertThat(c.state()).isNull());
        assertThat(service.enqueue("kakao", null)).isTrue();
    }

    @Test
    void 전체_실행은_이미_대기_중인_회사를_건너뛴다() {
        service.enqueue("toss", null);

        List<String> queued = service.enqueueAll(null);

        assertThat(queued).hasSize(CompanyEnums.values().length - 1).doesNotContain("TOSS");
        assertThat(service.status().companies()).allSatisfy(c -> assertThat(c.state()).isEqualTo("QUEUED"));
    }

    @Test
    void 모르는_회사는_거절한다() {
        assertThatThrownBy(() -> service.enqueue("google", null))
            .isInstanceOf(AdminCrawlService.UnknownCompanyException.class);
    }

    @Test
    void DB_조회가_실패해도_현황은_회사_목록을_돌려준다() {
        when(recorder.latestByCompany()).thenThrow(new RuntimeException("db down"));

        AdminCrawlStatusResponse status = service.status();

        assertThat(status.companies()).hasSize(CompanyEnums.values().length);
    }
}

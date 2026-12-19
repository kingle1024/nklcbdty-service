package com.nklcbdty.api.crawler.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.nklcbdty.api.common.KvCacheRefresher;
import com.nklcbdty.api.crawler.common.CompanyEnums;
import com.nklcbdty.api.crawler.common.CrawlerCommonService;
import com.nklcbdty.api.crawler.interfaces.JobCrawler;
import com.nklcbdty.api.crawler.service.CoupangJobCrawlerService;
import com.nklcbdty.api.crawler.service.DaangnJobCrawlerService;
import com.nklcbdty.api.crawler.service.KakaoCrawlerService;
import com.nklcbdty.api.crawler.service.NaverJobCrawlerService;
import com.nklcbdty.api.crawler.service.YanoljaCralwerService;
import com.nklcbdty.common.vo.Job_mst;

class CompanyCrawlRunnerTest {

    private final JobCrawler baemin = mock(JobCrawler.class);
    private final CrawlerCommonService commonService = mock(CrawlerCommonService.class);
    private final KvCacheRefresher kv = mock(KvCacheRefresher.class);
    private final CrawlRunRecorder recorder = mock(CrawlRunRecorder.class);
    private CompanyCrawlRunner runner;

    @BeforeEach
    void setUp() {
        runner = new CompanyCrawlRunner(
            mock(NaverJobCrawlerService.class), mock(KakaoCrawlerService.class), mock(JobCrawler.class),
            mock(CoupangJobCrawlerService.class), baemin, mock(DaangnJobCrawlerService.class),
            mock(JobCrawler.class), mock(YanoljaCralwerService.class), commonService, kv, recorder);
        when(recorder.start(any(), any(), any())).thenReturn(7L);
    }

    @Test
    void 성공하면_신규_건수와_함께_기록하고_목록_캐시를_갱신한다() throws Exception {
        List<Job_mst> items = List.of(new Job_mst(), new Job_mst());
        when(baemin.crawlJobs()).thenReturn(CompletableFuture.completedFuture(items));
        when(commonService.saveAll(anyList())).thenReturn(items);

        List<Job_mst> saved = runner.run(CompanyEnums.BAEMIN, CrawlTrigger.ADMIN, "admin");

        assertThat(saved).hasSize(2);
        verify(recorder).start("BAEMIN", CrawlTrigger.ADMIN, "admin");
        verify(recorder).succeed(7L, 2);
        verify(kv).refreshAfterCrawl("BAEMIN");
    }

    @Test
    void 실패하면_원인을_기록하고_예외를_다시_던진다() {
        when(baemin.crawlJobs()).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("403")));

        assertThatThrownBy(() -> runner.run(CompanyEnums.BAEMIN, CrawlTrigger.SCHEDULE, null))
            .isInstanceOf(ExecutionException.class);

        verify(recorder).fail(eq(7L), contains("IllegalStateException: 403"));
        verify(recorder, never()).succeed(any(), any(Integer.class));
        verify(commonService, never()).saveAll(anyList());
    }

    @Test
    void 모든_회사를_지원한다() {
        assertThat(runner.companies()).containsExactly(CompanyEnums.values());
    }
}

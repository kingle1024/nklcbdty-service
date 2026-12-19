package com.nklcbdty.api.crawler.run;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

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

import lombok.extern.slf4j.Slf4j;

/**
 * 회사 한 곳의 크롤: 크롤 → LLM 보정 → 저장 → KV 목록 캐시 갱신, 그리고 crawl_run 기록.
 *
 * <p>정기 크롤(/api/crawler)과 관리자 버튼이 같은 경로를 타게 해서, 관리자 현황표에 매일 아침 크롤 결과도
 * 같이 보이게 한다.</p>
 *
 * <p>KV 갱신 순서가 중요하다. {@code saveAll} 의 {@code @CacheEvict} 는 메서드가 <b>반환된 뒤</b>에
 * Redis 를 비우므로, 반드시 저장이 끝난 다음에 목록을 다시 만든다.</p>
 */
@Slf4j
@Component
public class CompanyCrawlRunner {

    /** 한 회사 크롤이 이보다 오래 걸리면 멈춘 것으로 본다(정상은 길어야 몇 분). */
    static final long TIMEOUT_MINUTES = 15;

    private final Map<CompanyEnums, Supplier<CompletableFuture<List<Job_mst>>>> crawlers;
    private final CrawlerCommonService commonService;
    private final KvCacheRefresher kvCacheRefresher;
    private final CrawlRunRecorder recorder;

    public CompanyCrawlRunner(
        NaverJobCrawlerService naverJobCrawlerService,
        KakaoCrawlerService kakaoCrawlerService,
        @Qualifier("lineJobCrawlerService") JobCrawler lineJobCrawlerService,
        CoupangJobCrawlerService coupangJobCrawlerService,
        @Qualifier("baeminJobCrawlerService") JobCrawler baeminJobCrawlerService,
        DaangnJobCrawlerService daangnJobCrawlerService,
        @Qualifier("tossJobCrawlerService") JobCrawler tossJobCrawlerService,
        YanoljaCralwerService yanoljaCralwerService,
        CrawlerCommonService commonService,
        KvCacheRefresher kvCacheRefresher,
        CrawlRunRecorder recorder) {

        Map<CompanyEnums, Supplier<CompletableFuture<List<Job_mst>>>> map = new LinkedHashMap<>();
        map.put(CompanyEnums.NAVER, naverJobCrawlerService::crawlJobs);
        map.put(CompanyEnums.KAKAO, kakaoCrawlerService::crawlJobs);
        map.put(CompanyEnums.LINE, lineJobCrawlerService::crawlJobs);
        map.put(CompanyEnums.COUPANG, coupangJobCrawlerService::crawlJobs);
        map.put(CompanyEnums.BAEMIN, baeminJobCrawlerService::crawlJobs);
        map.put(CompanyEnums.DAANGN, daangnJobCrawlerService::crawlJobs);
        map.put(CompanyEnums.TOSS, tossJobCrawlerService::crawlJobs);
        map.put(CompanyEnums.YANOLJA, yanoljaCralwerService::crawlJobs);
        this.crawlers = Collections.unmodifiableMap(map);
        this.commonService = commonService;
        this.kvCacheRefresher = kvCacheRefresher;
        this.recorder = recorder;
    }

    /** 크롤러가 있는 회사 목록(표시 순서). */
    public List<CompanyEnums> companies() {
        return List.copyOf(crawlers.keySet());
    }

    public boolean supports(CompanyEnums company) {
        return company != null && crawlers.containsKey(company);
    }

    /**
     * 지금 이 스레드에서 크롤한다. 실패하면 crawl_run 에 FAILED 로 남기고 예외를 그대로 던진다.
     *
     * @return 새로 저장된 공고
     */
    public List<Job_mst> run(CompanyEnums company, CrawlTrigger trigger, String requestedBy) throws Exception {
        Supplier<CompletableFuture<List<Job_mst>>> crawl = crawlers.get(company);
        if (crawl == null) {
            throw new IllegalArgumentException("크롤러가 없는 회사: " + company);
        }
        Long runId = recorder.start(company.getCompanyCd(), trigger, requestedBy);
        try {
            List<Job_mst> items = crawl.get().get(TIMEOUT_MINUTES, TimeUnit.MINUTES);
            if (items == null) {
                items = Collections.emptyList();
            }
            commonService.refineJobItemBygemini(items);
            List<Job_mst> saved = commonService.saveAll(items);
            kvCacheRefresher.refreshAfterCrawl(company.getCompanyCd());
            recorder.succeed(runId, saved == null ? 0 : saved.size());
            log.info("크롤 완료 {} ({}) — 신규 {}건", company, trigger, saved == null ? 0 : saved.size());
            return saved;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            recorder.fail(runId, "중단됨");
            throw e;
        } catch (Exception e) {
            Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
            String message = cause.getClass().getSimpleName()
                + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
            recorder.fail(runId, message);
            throw e;
        }
    }
}

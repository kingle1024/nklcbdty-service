package com.nklcbdty.api.admin.crawl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.nklcbdty.api.crawler.common.CompanyEnums;
import com.nklcbdty.api.crawler.run.CompanyCrawlRunner;
import com.nklcbdty.api.crawler.run.CrawlRun;
import com.nklcbdty.api.crawler.run.CrawlRunRecorder;
import com.nklcbdty.api.crawler.run.CrawlTrigger;

import lombok.extern.slf4j.Slf4j;

/**
 * 관리자 화면의 크롤 재실행과 크롤링 현황.
 *
 * <p>크롤은 회사 하나에 수십 초~몇 분, 전체는 20분 넘게 걸린다. HTTP 요청 안에서 기다리면 게이트웨이
 * 타임아웃(5xx)에 걸리고, CloudType 은 5xx 에서 CORS 헤더를 지워 화면엔 네트워크 오류로만 보인다.
 * 그래서 요청은 큐에 넣고 바로 돌려주고, 화면은 현황을 다시 읽어 진행을 본다.</p>
 *
 * <p>실행은 스레드 하나로 한 회사씩 차례로 한다. 크롤러들이 외부 채용 사이트와 Gemini 를 부르므로 동시에
 * 몰아 치면 차단·쿼터 초과 위험이 있고, 07:00 정기 크롤과 겹쳐도 부담이 적다.</p>
 *
 * <p>"전체 실행" 은 기존 {@code /api/crawler?company=all} 과 다르다 — 그쪽은 job_mst 를 통째로 지우고
 * 다시 넣지만, 여기서는 회사별 크롤을 차례로 돌릴 뿐 아무것도 지우지 않는다.</p>
 */
@Slf4j
@Service
public class AdminCrawlService {

    static final int RECENT_LIMIT = 30;

    private final CompanyCrawlRunner runner;
    private final CrawlRunRecorder recorder;
    private final JdbcTemplate jdbcTemplate;
    private final ExecutorService executor;

    /** 큐에 들어갔거나 실행 중인 회사 → 상태(QUEUED/RUNNING). */
    private final Map<CompanyEnums, String> inFlight = new ConcurrentHashMap<>();

    // 생성자가 둘이라 스프링이 고를 것을 못박는다. 빠지면 "No default constructor found" 로 기동이 죽는다.
    @Autowired
    public AdminCrawlService(CompanyCrawlRunner runner, CrawlRunRecorder recorder, JdbcTemplate jdbcTemplate) {
        this(runner, recorder, jdbcTemplate, Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "admin-crawl");
            t.setDaemon(true);
            return t;
        }));
    }

    AdminCrawlService(CompanyCrawlRunner runner, CrawlRunRecorder recorder, JdbcTemplate jdbcTemplate,
        ExecutorService executor) {
        this.runner = runner;
        this.recorder = recorder;
        this.jdbcTemplate = jdbcTemplate;
        this.executor = executor;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /**
     * 회사 하나를 큐에 넣는다.
     *
     * @throws UnknownCompanyException 크롤러가 없는 회사
     * @return false 면 이미 큐에 있거나 실행 중이라 새로 넣지 않았다
     */
    public boolean enqueue(String companyCd, String requestedBy) {
        CompanyEnums company = CompanyEnums.fromCompanyCd(companyCd);
        if (!runner.supports(company)) {
            throw new UnknownCompanyException(companyCd);
        }
        return submit(company, requestedBy);
    }

    /** 모든 회사를 큐에 넣는다. 이미 대기·실행 중인 회사는 건너뛴다. @return 새로 넣은 회사 코드 */
    public List<String> enqueueAll(String requestedBy) {
        List<String> queued = new ArrayList<>();
        for (CompanyEnums company : runner.companies()) {
            if (submit(company, requestedBy)) {
                queued.add(company.getCompanyCd());
            }
        }
        return queued;
    }

    private boolean submit(CompanyEnums company, String requestedBy) {
        if (inFlight.putIfAbsent(company, "QUEUED") != null) {
            return false;
        }
        try {
            executor.submit(() -> execute(company, requestedBy));
            return true;
        } catch (RuntimeException e) {
            inFlight.remove(company);
            throw e;
        }
    }

    private void execute(CompanyEnums company, String requestedBy) {
        inFlight.put(company, "RUNNING");
        try {
            runner.run(company, CrawlTrigger.ADMIN, requestedBy);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // 실패 내용은 crawl_run 에 이미 남았다.
            log.warn("관리자 크롤 실패 {}: {}", company, e.getMessage());
        } finally {
            inFlight.remove(company);
        }
    }

    public AdminCrawlStatusResponse status() {
        Map<String, CrawlRun> latest = safe(recorder::latestByCompany, new HashMap<>());
        Map<String, LocalDateTime> lastSuccess = safe(recorder::lastSuccessByCompany, new HashMap<>());
        Map<String, long[]> jobStats = safe(this::jobStatsByCompany, new HashMap<>());

        List<AdminCrawlStatusResponse.CompanyStatus> companies = new ArrayList<>();
        for (CompanyEnums company : runner.companies()) {
            String cd = company.getCompanyCd();
            long[] stats = jobStats.getOrDefault(cd, new long[3]);
            companies.add(new AdminCrawlStatusResponse.CompanyStatus(
                cd,
                company.getCompanyNm(),
                inFlight.get(company),
                latest.get(cd),
                lastSuccess.get(cd),
                stats[0],
                stats[1],
                stats[2]));
        }
        List<CrawlRun> recent = safe(() -> recorder.recent(RECENT_LIMIT), List.of());
        return new AdminCrawlStatusResponse(companies, recent);
    }

    /**
     * 회사별 [노출 중, 전체, 링크점검 실패] 공고 수.
     *
     * <p>노출 중 조건은 목록 API(JobRepositoryImpl#findActiveJobs)와 같다. 링크점검 실패는 batch 가
     * 상세페이지 조회에 실패했을 때 찍는 end_date=2000-01-01 표시다 — 마감이 아니다.</p>
     */
    Map<String, long[]> jobStatsByCompany() {
        Map<String, long[]> result = new HashMap<>();
        jdbcTemplate.query(
            "SELECT company_cd,"
                + " SUM(CASE WHEN job_detail_link IS NOT NULL AND anno_subject IS NOT NULL AND ("
                + "   end_date IS NULL OR end_date IN ('영입종료시', '영업종료시')"
                + "   OR STR_TO_DATE(end_date, '%Y-%m-%d %H:%i:%s') >= CURDATE()) THEN 1 ELSE 0 END) AS live_count,"
                + " COUNT(*) AS total_count,"
                + " SUM(CASE WHEN end_date LIKE '2000-01-01%' THEN 1 ELSE 0 END) AS link_error_count"
                + " FROM job_mst WHERE company_cd IS NOT NULL GROUP BY company_cd",
            rs -> {
                result.put(rs.getString("company_cd").toUpperCase(), new long[] {
                    rs.getLong("live_count"), rs.getLong("total_count"), rs.getLong("link_error_count")});
            });
        return result;
    }

    private <T> T safe(java.util.function.Supplier<T> query, T fallback) {
        try {
            return query.get();
        } catch (Exception e) {
            log.warn("크롤링 현황 조회 일부 실패: {}", e.getMessage());
            return fallback;
        }
    }

    public static class UnknownCompanyException extends RuntimeException {
        public UnknownCompanyException(String companyCd) {
            super("크롤러가 없는 회사입니다: " + companyCd);
        }
    }
}

package com.nklcbdty.api.admin.crawl;

import java.time.LocalDateTime;
import java.util.List;

import com.nklcbdty.api.crawler.run.CrawlRun;

/**
 * 관리자 크롤링 현황.
 *
 * @param companies 회사별 현황(표시 순서)
 * @param recent    최근 실행 이력(최신순)
 */
public record AdminCrawlStatusResponse(List<CompanyStatus> companies, List<CrawlRun> recent) {

    /**
     * @param state          지금 큐에 있거나 실행 중이면 QUEUED/RUNNING, 아니면 null
     * @param lastRun        가장 최근 실행(정기·관리자 모두). 한 번도 기록이 없으면 null
     * @param lastSuccessAt  마지막으로 성공한 시각
     * @param liveCount      지금 목록에 노출되는 공고 수
     * @param totalCount     job_mst 에 쌓인 전체 공고 수
     * @param linkErrorCount 링크 점검이 상세페이지를 못 열어 숨겨진 공고 수(end_date=2000-01-01)
     */
    public record CompanyStatus(
        String companyCd,
        String companyNm,
        String state,
        CrawlRun lastRun,
        LocalDateTime lastSuccessAt,
        long liveCount,
        long totalCount,
        long linkErrorCount
    ) {
    }
}

package com.nklcbdty.api.crawler.run;

import java.time.LocalDateTime;

/**
 * crawl_run 한 행.
 *
 * @param newCount 이번 실행에서 새로 저장한 공고 수. 기존 공고의 마감일 갱신은 세지 않는다.
 */
public record CrawlRun(
    long id,
    String companyCd,
    String trigger,
    String status,
    LocalDateTime startedAt,
    LocalDateTime finishedAt,
    Integer newCount,
    String errorMessage,
    String requestedBy
) {
}

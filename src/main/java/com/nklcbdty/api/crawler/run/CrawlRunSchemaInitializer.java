package com.nklcbdty.api.crawler.run;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.nklcbdty.api.common.db.DatabaseReachability;

import lombok.extern.slf4j.Slf4j;

/**
 * 크롤 실행 이력 테이블(crawl_run)을 만든다.
 *
 * <p>ddl-auto=none 이라 JPA 가 만들어 주지 않는다. 기동 시점에 RUNNING 으로 남은 행은 이전 컨테이너가
 * 크롤 도중 내려간 것이므로 실패로 닫는다 — 그대로 두면 관리자 화면에 영원히 "실행 중" 으로 보인다.</p>
 *
 * <p>여기서 실패해도 앱 기동은 막지 않는다 — 기동이 죽으면 CloudType 은 옛 컨테이너를 계속 띄워 둔다.</p>
 */
@Slf4j
@Component
public class CrawlRunSchemaInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    public CrawlRunSchemaInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!DatabaseReachability.isReachable(jdbcTemplate)) {
            log.warn("[CrawlRunSchemaInitializer] DB 연결 불가 → 스키마 확인을 건너뛴다");
            return;
        }
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS crawl_run ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + " company_cd VARCHAR(32) NOT NULL,"
                    + " trigger_source VARCHAR(16) NOT NULL,"
                    + " status VARCHAR(16) NOT NULL,"
                    + " started_at DATETIME NOT NULL,"
                    + " finished_at DATETIME NULL,"
                    + " new_count INT NULL,"
                    + " error_message VARCHAR(500) NULL,"
                    + " requested_by VARCHAR(64) NULL,"
                    + " INDEX idx_crawl_run_company (company_cd, id)"
                    + ") DEFAULT CHARSET=utf8mb4");
            int closed = jdbcTemplate.update(
                "UPDATE crawl_run SET status = 'FAILED', finished_at = NOW(),"
                    + " error_message = '서버 재시작으로 중단됨' WHERE status = 'RUNNING'");
            if (closed > 0) {
                log.warn("crawl_run: 이전 컨테이너에서 끝나지 않은 크롤 {}건을 실패로 닫음", closed);
            }
        } catch (Exception e) {
            log.error("crawl_run 준비 실패 — 관리자 크롤링 현황이 비어 보일 수 있다", e);
        }
    }
}

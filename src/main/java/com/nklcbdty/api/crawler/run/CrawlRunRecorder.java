package com.nklcbdty.api.crawler.run;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * crawl_run 기록·조회. 기록이 실패해도 크롤 자체는 막지 않는다(로그만 남긴다).
 */
@Slf4j
@Component
public class CrawlRunRecorder {

    private static final int ERROR_MAX = 500;

    private static final RowMapper<CrawlRun> ROW = (rs, i) -> new CrawlRun(
        rs.getLong("id"),
        rs.getString("company_cd"),
        rs.getString("trigger_source"),
        rs.getString("status"),
        toLocal(rs.getTimestamp("started_at")),
        toLocal(rs.getTimestamp("finished_at")),
        (Integer) rs.getObject("new_count"),
        rs.getString("error_message"),
        rs.getString("requested_by"));

    private final JdbcTemplate jdbcTemplate;

    public CrawlRunRecorder(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 실행 시작. 기록 실패 시 null — 이후 {@link #finish} 는 아무것도 안 한다. */
    public Long start(String companyCd, CrawlTrigger trigger, String requestedBy) {
        try {
            KeyHolder keys = new GeneratedKeyHolder();
            jdbcTemplate.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO crawl_run (company_cd, trigger_source, status, started_at, requested_by)"
                        + " VALUES (?, ?, 'RUNNING', NOW(), ?)",
                    Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, companyCd);
                ps.setString(2, trigger.name());
                ps.setString(3, requestedBy);
                return ps;
            }, keys);
            Number key = keys.getKey();
            return key == null ? null : key.longValue();
        } catch (Exception e) {
            log.warn("crawl_run 시작 기록 실패({}): {}", companyCd, e.getMessage());
            return null;
        }
    }

    public void succeed(Long runId, int newCount) {
        finish(runId, "SUCCESS", newCount, null);
    }

    public void fail(Long runId, String errorMessage) {
        finish(runId, "FAILED", null, errorMessage);
    }

    private void finish(Long runId, String status, Integer newCount, String errorMessage) {
        if (runId == null) {
            return;
        }
        String error = errorMessage;
        if (error != null && error.length() > ERROR_MAX) {
            error = error.substring(0, ERROR_MAX);
        }
        try {
            jdbcTemplate.update(
                "UPDATE crawl_run SET status = ?, finished_at = NOW(), new_count = ?, error_message = ? WHERE id = ?",
                status, newCount, error, runId);
        } catch (Exception e) {
            log.warn("crawl_run 종료 기록 실패(id={}): {}", runId, e.getMessage());
        }
    }

    /** 회사별 가장 최근 실행 한 건. */
    public Map<String, CrawlRun> latestByCompany() {
        List<CrawlRun> rows = jdbcTemplate.query(
            "SELECT r.* FROM crawl_run r"
                + " JOIN (SELECT company_cd, MAX(id) AS id FROM crawl_run GROUP BY company_cd) m ON r.id = m.id",
            ROW);
        Map<String, CrawlRun> result = new HashMap<>();
        rows.forEach(r -> result.put(r.companyCd(), r));
        return result;
    }

    /** 회사별 마지막 성공 시각. */
    public Map<String, LocalDateTime> lastSuccessByCompany() {
        Map<String, LocalDateTime> result = new HashMap<>();
        jdbcTemplate.query(
            "SELECT company_cd, MAX(finished_at) AS at FROM crawl_run WHERE status = 'SUCCESS' GROUP BY company_cd",
            rs -> {
                result.put(rs.getString("company_cd"), toLocal(rs.getTimestamp("at")));
            });
        return result;
    }

    /** 최근 실행 이력(최신순). */
    public List<CrawlRun> recent(int limit) {
        return jdbcTemplate.query("SELECT * FROM crawl_run ORDER BY id DESC LIMIT ?", ROW, limit);
    }

    private static LocalDateTime toLocal(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}

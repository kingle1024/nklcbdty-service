package com.nklcbdty.api.common.db;

import java.sql.Connection;
import java.util.Map;
import java.util.WeakHashMap;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;

import lombok.extern.slf4j.Slf4j;

/**
 * DB 에 지금 붙을 수 있는지 한 번만 확인하고, 안 되면 잠시 기억해 둔다.
 *
 * <p>DB 가 죽어 있으면 SQL 한 줄마다 연결 타임아웃(약 30초)을 기다린다. 기동 시 스키마 초기화들이
 * 컬럼마다 ALTER 를 날리기 때문에, 그대로 두면 기동이 몇 분씩 멈추고 같은 스택트레이스가 수십 번
 * 쌓였다(2026-12-17 cloudtype DB 장애). 첫 확인에서 실패하면 {@link #DOWN_MILLIS} 동안은 바로
 * false 를 돌려줘서, 나머지 초기화·스케줄 작업이 타임아웃을 다시 기다리지 않고 건너뛰게 한다.
 *
 * <p>DataSource 별로 상태를 따로 둔다 — 테스트처럼 DataSource 가 여러 개여도 서로 영향을 주지 않는다.
 */
@Slf4j
public final class DatabaseReachability {

    static final long DOWN_MILLIS = 60_000L;

    private static final Map<DataSource, Long> DOWN_UNTIL = new WeakHashMap<>();

    private DatabaseReachability() {
    }

    public static boolean isReachable(JdbcTemplate jdbcTemplate) {
        DataSource ds = jdbcTemplate.getDataSource();
        return ds == null || isReachable(ds);
    }

    public static boolean isReachable(DataSource ds) {
        synchronized (DOWN_UNTIL) {
            Long until = DOWN_UNTIL.get(ds);
            if (until != null && System.currentTimeMillis() < until) return false;
        }
        try (Connection ignored = ds.getConnection()) {
            Long was;
            synchronized (DOWN_UNTIL) {
                was = DOWN_UNTIL.remove(ds);
            }
            if (was != null) log.info("[DB] 연결 복구됨");
            return true;
        } catch (Exception e) {
            synchronized (DOWN_UNTIL) {
                DOWN_UNTIL.put(ds, System.currentTimeMillis() + DOWN_MILLIS);
            }
            log.warn("[DB] 연결 불가 → {}초 동안 DB 작업을 건너뛴다: {}", DOWN_MILLIS / 1000, rootMessage(e));
            return false;
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t == e ? String.valueOf(e.getMessage()) : e.getMessage() + " (" + t.getMessage() + ")";
    }
}

package com.nklcbdty.api.common.cache;

import java.util.function.LongSupplier;

import lombok.extern.slf4j.Slf4j;

/**
 * Redis 에 한 번 실패하면 잠시 기억해 두고, 그동안은 Redis 를 건너뛰게 한다.
 *
 * <p>Redis 에 붙지 못하면 캐시 연산 하나마다 Lettuce commandTimeout(2초)을 기다린다.
 * 응답 캐시가 Redis 였을 때 1KB 짜리 {@code /api/category/list} 가 매 요청 4.5초(GET 2초 + PUT 2초
 * + DB 0.5초)가 걸렸다(2026-12-19). 첫 실패 뒤 {@link #DOWN_MILLIS} 동안은 {@link #isOpen()} 이
 * true 를 돌려줘서 Redis 를 건너뛰게 한다. 시간이 지나면 다음 호출이 한 번 다시 시도해 본다.
 * 지금 응답 캐시는 메모리(Caffeine)로 옮겼고, 리프레시 토큰 저장이 이 차단기를 쓴다.</p>
 *
 * <p>{@link com.nklcbdty.api.common.db.DatabaseReachability} 와 같은 방식이다. 다만 Redis 는
 * 연결 팩토리가 하나뿐이라 정적 맵 대신 스프링 빈 하나로 상태를 든다.</p>
 */
@Slf4j
public class RedisReachability {

    static final long DOWN_MILLIS = 60_000L;

    private final LongSupplier clock;

    private volatile long downUntil;
    private volatile String lastError;

    public RedisReachability() {
        this(System::currentTimeMillis);
    }

    RedisReachability(LongSupplier clock) {
        this.clock = clock;
    }

    /** true 면 Redis 를 건너뛴다(최근 {@link #DOWN_MILLIS} 안에 실패했다). */
    public boolean isOpen() {
        return clock.getAsLong() < downUntil;
    }

    /** Redis 연산이 실패했다. 이후 {@link #DOWN_MILLIS} 동안 Redis 를 건너뛴다. */
    public void markDown(Throwable e) {
        boolean wasUp = downUntil == 0;
        downUntil = clock.getAsLong() + DOWN_MILLIS;
        lastError = describe(e);
        if (wasUp) {
            log.warn("[Redis] 연결 불가 → {}초 동안 캐시를 건너뛰고 DB 를 바로 조회한다: {}",
                DOWN_MILLIS / 1000, lastError);
        } else {
            log.debug("[Redis] 재시도 실패 → {}초 더 건너뛴다: {}", DOWN_MILLIS / 1000, lastError);
        }
    }

    /** Redis 연산이 성공했다. 끊겨 있었다면 복구를 알린다. */
    public void markUp() {
        if (downUntil != 0) {
            downUntil = 0;
            lastError = null;
            log.info("[Redis] 연결 복구됨 — 캐시를 다시 쓴다");
        }
    }

    /** 다시 시도하기까지 남은 시간(초). 건너뛰는 중이 아니면 0. */
    public long retryInSeconds() {
        long left = downUntil - clock.getAsLong();
        return left > 0 ? (left + 999) / 1000 : 0;
    }

    /** 마지막 실패 원인(주소는 가린다). 실패한 적 없거나 복구됐으면 null. */
    public String lastError() {
        return lastError;
    }

    /**
     * 실패 원인을 한 줄로 만든다. /api/version 으로 밖에 보이므로 host:port 는 가린다.
     * 예) "RedisConnectionException: Unable to connect to <host> (RedisCommandExecutionException: WRONGPASS ...)"
     */
    public static String describe(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String text = e.getClass().getSimpleName() + ": " + e.getMessage();
        if (root != e) {
            text += " (" + root.getClass().getSimpleName() + ": " + root.getMessage() + ")";
        }
        return text.replaceAll("[\\w.-]+:\\d{2,5}", "<host>");
    }
}

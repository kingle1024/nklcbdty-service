package com.nklcbdty.api.common.version;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.nklcbdty.api.common.cache.RedisReachability;
import com.nklcbdty.api.common.db.DatabaseReachability;

/**
 * Redis·DB 에 지금 붙는지, 얼마나 걸리는지 잰다. {@code /api/version} 에 실린다.
 *
 * <p>왜 필요한가: 2026-12-19 Redis 비밀번호가 어긋나 캐시가 통째로 죽어 있었는데, 밖에서 보이는
 * 증상은 "응답이 4초씩 걸린다" 뿐이었다. actuator 는 401 이고 CloudType 로그는 브라우저로만 볼 수
 * 있어서 원인을 콘솔까지 들어가 찾아야 했다. curl 한 번으로 보이게 한다.</p>
 *
 * <p>죽어 있다고 기억된 동안(1분)은 다시 접속해 보지 않는다 — 이 엔드포인트가 타임아웃만큼
 * 느려지지 않게. 그때는 {@code skipped: true} 와 다시 시도하기까지 남은 초를 보여준다.</p>
 *
 * <p>인증 없이 열린 엔드포인트라 실패 원인에서 host:port 는 가린다.</p>
 */
@Component
public class ConnectionHealth {

    private final ObjectProvider<RedisConnectionFactory> redisFactory;
    private final ObjectProvider<RedisReachability> redisReachability;
    private final ObjectProvider<DataSource> dataSource;

    public ConnectionHealth(ObjectProvider<RedisConnectionFactory> redisFactory,
                            ObjectProvider<RedisReachability> redisReachability,
                            ObjectProvider<DataSource> dataSource) {
        this.redisFactory = redisFactory;
        this.redisReachability = redisReachability;
        this.dataSource = dataSource;
    }

    public Map<String, Object> redis() {
        RedisConnectionFactory factory = redisFactory.getIfAvailable();
        RedisReachability breaker = redisReachability.getIfAvailable();
        if (factory == null) {
            return status("NONE", null, null);
        }
        if (breaker != null && breaker.isOpen()) {
            Map<String, Object> body = status("DOWN", null, breaker.lastError());
            body.put("skipped", true);
            body.put("retryInSeconds", breaker.retryInSeconds());
            return body;
        }
        long start = System.nanoTime();
        try (RedisConnection connection = factory.getConnection()) {
            connection.ping();
            if (breaker != null) breaker.markUp();
            return status("UP", elapsedMs(start), null);
        } catch (RuntimeException e) {
            if (breaker != null) breaker.markDown(e);
            return status("DOWN", elapsedMs(start), RedisReachability.describe(e));
        }
    }

    public Map<String, Object> db() {
        DataSource ds = dataSource.getIfAvailable();
        if (ds == null) {
            return status("NONE", null, null);
        }
        long start = System.nanoTime();
        if (!DatabaseReachability.isReachable(ds)) {
            // 실패 원인은 DatabaseReachability 가 로그로 남긴다. 연결 문자열이 섞일 수 있어 밖에는 안 싣는다.
            return status("DOWN", elapsedMs(start), null);
        }
        try {
            new JdbcTemplate(ds).queryForObject("SELECT 1", Integer.class);
            return status("UP", elapsedMs(start), null);
        } catch (RuntimeException e) {
            return status("DOWN", elapsedMs(start), e.getClass().getSimpleName());
        }
    }

    private static Map<String, Object> status(String status, Long ms, String error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        if (ms != null) body.put("ms", ms);
        if (error != null) body.put("error", error);
        return body;
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}

package com.nklcbdty.api.common.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.data.redis.RedisConnectionFailureException;

class CircuitBreakingCacheManagerTest {

    private final AtomicLong now = new AtomicLong(0);
    private final RedisReachability breaker = new RedisReachability(now::get);
    private final FlakyCache flaky = new FlakyCache("jobList");
    private final Cache cache;

    CircuitBreakingCacheManagerTest() {
        SimpleCacheManager simple = new SimpleCacheManager();
        simple.setCaches(java.util.List.of(flaky));
        simple.afterPropertiesSet();
        cache = new CircuitBreakingCacheManager(simple, breaker).getCache("jobList");
    }

    @Test
    void 한_번_실패하면_1분_동안은_Redis_에_가지_않는다() {
        flaky.down.set(true);

        // 첫 조회는 Redis 까지 갔다가 실패한다(→ CacheErrorHandler 가 삼키고 DB 로 폴백).
        assertThatThrownBy(() -> cache.get("ALL")).isInstanceOf(RedisConnectionFailureException.class);
        assertThat(flaky.calls).hasValue(1);
        assertThat(breaker.isOpen()).isTrue();

        // 그 뒤 PUT·GET·EVICT 는 Redis 를 건드리지 않는다 = 타임아웃을 기다리지 않는다.
        cache.put("ALL", "json");
        assertThat(cache.get("ALL")).isNull();
        assertThat(cache.get("ALL", String.class)).isNull();
        cache.evict("ALL");
        assertThat(flaky.calls).hasValue(1);

        // 1분이 지나면 한 번 다시 시도한다. 살아났으면 그대로 캐시를 쓴다.
        flaky.down.set(false);
        now.addAndGet(RedisReachability.DOWN_MILLIS);
        cache.put("ALL", "json");
        assertThat(cache.get("ALL").get()).isEqualTo("json");
        assertThat(breaker.isOpen()).isFalse();
    }

    @Test
    void 건너뛰는_동안_sync_조회는_원래_메서드를_바로_부른다() {
        breaker.markDown(new RedisConnectionFailureException("down"));

        String value = cache.get("ALL", () -> "from-db");

        assertThat(value).isEqualTo("from-db");
        assertThat(flaky.calls).hasValue(0);
    }

    @Test
    void 원래_메서드가_던진_예외로는_차단기를_열지_않는다() {
        assertThatThrownBy(() -> cache.get("ALL", () -> {
            throw new IllegalStateException("DB 오류");
        })).isInstanceOf(Cache.ValueRetrievalException.class);

        assertThat(breaker.isOpen()).isFalse();
    }

    /** down 이면 모든 연산이 Redis 연결 실패를 던지는 캐시. */
    static final class FlakyCache extends ConcurrentMapCache {

        final AtomicBoolean down = new AtomicBoolean();
        final AtomicInteger calls = new AtomicInteger();

        FlakyCache(String name) {
            super(name);
        }

        private void hit() {
            calls.incrementAndGet();
            if (down.get()) throw new RedisConnectionFailureException("Unable to connect to Redis");
        }

        @Override
        public ValueWrapper get(Object key) {
            hit();
            return super.get(key);
        }

        @Override
        public void put(Object key, Object value) {
            hit();
            super.put(key, value);
        }

        @Override
        public void evict(Object key) {
            hit();
            super.evict(key);
        }
    }
}

package com.nklcbdty.api.common.cache;

import java.util.Collection;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.lang.Nullable;

/**
 * Redis 캐시 앞에 {@link RedisReachability} 를 끼운다.
 *
 * <ul>
 *   <li>Redis 를 건너뛰는 중이면: 조회는 캐시 미스(null), 저장·무효화는 아무것도 안 한다.
 *       스프링이 원래 메서드를 그대로 실행하므로 결과는 DB 에서 바로 나온다 — 타임아웃 대기 없음.</li>
 *   <li>연산이 실패하면: 차단기를 열고 예외는 그대로 올린다. 로그는
 *       {@link com.nklcbdty.api.common.CacheConfig#errorHandler()} 가 남기고 DB 로 폴백한다.</li>
 *   <li>연산이 성공하면: 차단기를 닫는다(복구).</li>
 * </ul>
 *
 * <p>건너뛰는 동안 놓친 무효화는 Redis 쪽 TTL(1시간)이 걷어간다. 어차피 그 시간엔 Redis 에
 * 닿지 않으니 무효화를 시도해도 실패했을 것이다.</p>
 */
public class CircuitBreakingCacheManager implements CacheManager {

    private final CacheManager delegate;
    private final RedisReachability reachability;
    private final ConcurrentMap<String, Cache> caches = new ConcurrentHashMap<>();

    public CircuitBreakingCacheManager(CacheManager delegate, RedisReachability reachability) {
        this.delegate = delegate;
        this.reachability = reachability;
    }

    @Override
    @Nullable
    public Cache getCache(String name) {
        Cache cached = caches.get(name);
        if (cached != null) {
            return cached;
        }
        // RedisCacheManager.getCache 는 Redis 에 접속하지 않는다(설정 객체만 만든다).
        Cache target = delegate.getCache(name);
        if (target == null) {
            return null;
        }
        return caches.computeIfAbsent(name, n -> new CircuitBreakingCache(target, reachability));
    }

    @Override
    public Collection<String> getCacheNames() {
        return delegate.getCacheNames();
    }

    static final class CircuitBreakingCache implements Cache {

        private final Cache target;
        private final RedisReachability reachability;

        CircuitBreakingCache(Cache target, RedisReachability reachability) {
            this.target = target;
            this.reachability = reachability;
        }

        @Override
        public String getName() {
            return target.getName();
        }

        @Override
        public Object getNativeCache() {
            return target.getNativeCache();
        }

        @Override
        @Nullable
        public ValueWrapper get(Object key) {
            if (reachability.isOpen()) {
                return null;
            }
            return guard(() -> target.get(key));
        }

        @Override
        @Nullable
        public <T> T get(Object key, @Nullable Class<T> type) {
            if (reachability.isOpen()) {
                return null;
            }
            return guard(() -> target.get(key, type));
        }

        @Override
        @Nullable
        public <T> T get(Object key, Callable<T> valueLoader) {
            if (reachability.isOpen()) {
                try {
                    return valueLoader.call();
                } catch (Exception e) {
                    throw new ValueRetrievalException(key, valueLoader, e);
                }
            }
            return guard(() -> target.get(key, valueLoader));
        }

        @Override
        @Nullable
        public CompletableFuture<?> retrieve(Object key) {
            if (reachability.isOpen()) {
                return null;
            }
            return guard(() -> target.retrieve(key));
        }

        @Override
        public <T> CompletableFuture<T> retrieve(Object key, Supplier<CompletableFuture<T>> valueLoader) {
            if (reachability.isOpen()) {
                return valueLoader.get();
            }
            return guard(() -> target.retrieve(key, valueLoader));
        }

        @Override
        public void put(Object key, @Nullable Object value) {
            if (reachability.isOpen()) {
                return;
            }
            guard(() -> {
                target.put(key, value);
                return null;
            });
        }

        @Override
        @Nullable
        public ValueWrapper putIfAbsent(Object key, @Nullable Object value) {
            if (reachability.isOpen()) {
                return null;
            }
            return guard(() -> target.putIfAbsent(key, value));
        }

        @Override
        public void evict(Object key) {
            if (reachability.isOpen()) {
                return;
            }
            guard(() -> {
                target.evict(key);
                return null;
            });
        }

        @Override
        public boolean evictIfPresent(Object key) {
            if (reachability.isOpen()) {
                return false;
            }
            return guard(() -> target.evictIfPresent(key));
        }

        @Override
        public void clear() {
            if (reachability.isOpen()) {
                return;
            }
            guard(() -> {
                target.clear();
                return null;
            });
        }

        @Override
        public boolean invalidate() {
            if (reachability.isOpen()) {
                return false;
            }
            return guard(target::invalidate);
        }

        private <T> T guard(Supplier<T> op) {
            T result;
            try {
                result = op.get();
            } catch (ValueRetrievalException | UnsupportedOperationException e) {
                // 원래 메서드(DB 조회)가 던진 예외거나, 캐시 구현이 그 연산(retrieve 등)을 안 하는 경우다.
                // Redis 가 죽은 게 아니므로 차단기를 열지 않는다.
                throw e;
            } catch (RuntimeException e) {
                reachability.markDown(e);
                throw e;
            }
            reachability.markUp();
            return result;
        }
    }
}

package com.nklcbdty.api.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.nklcbdty.api.common.UtilityNklcb;
import com.nklcbdty.api.common.cache.RedisReachability;
import com.nklcbdty.api.user.repository.RefreshTokenRepository;
import com.nklcbdty.api.user.vo.RefreshTokenVo;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

/**
 * 리프레시 토큰 저장·검증.
 *
 * <p>DB(refresh_tokens)가 진실의 원천이고 Redis 는 빠른 조회용 캐시다.
 * 예전에는 Redis 에만 의존해서 Redis 가 비면(재시작·유실) 갱신이 전부 실패해
 * 사용자가 1시간마다 로그아웃되는 문제가 있었다.</p>
 *
 * <p>Redis 가 안 붙으면({@link RedisReachability}) 1분 동안 Redis 를 아예 건너뛴다. 안 그러면 로그인·갱신마다
 * commandTimeout(2초)을 기다린다. 2026-12-19 운영에서 Redis 외부 포트가 컨테이너 안에서 막혀 있었다.</p>
 *
 * <p>DB 검증은 userId+토큰해시 단위라 기기(브라우저)마다 각자의 리프레시 토큰이
 * 유효하다 — 다른 기기에서 로그인해도 기존 기기가 로그아웃되지 않는다.</p>
 */
@Slf4j
@Service
public class TokenService {
    private final RedisTemplate<String, Object> redisTemplate;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RedisReachability redisReachability;
    private final long REFRESH_TOKEN_EXPIRATION_DAYS = UtilityNklcb.REFRESH_TOKEN_EXPIRATION_DAYS;
    /** 여러 탭이 같은 토큰으로 동시에 갱신을 부르면 한쪽은 회전 직후의 옛 토큰을 내민다. 그 유예 시간. */
    private static final long ROTATED_TOKEN_GRACE_SECONDS = 60;

    @Autowired
    public TokenService(RedisTemplate<String, Object> redisTemplate, RefreshTokenRepository refreshTokenRepository,
                        RedisReachability redisReachability) {
        this.redisTemplate = redisTemplate;
        this.refreshTokenRepository = refreshTokenRepository;
        this.redisReachability = redisReachability;
    }

    public void saveRefreshToken(String userId, String refreshToken) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusDays(REFRESH_TOKEN_EXPIRATION_DAYS);
        String ipAddress = null;
        String userAgent = null;

        try {
            HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
            ipAddress = request.getRemoteAddr();
            userAgent = request.getHeader("User-Agent");
        } catch (IllegalStateException e) {
            log.warn("Cannot get HttpServletRequest outside of web request context: {}", e.getMessage());
        }

        try {
            RefreshTokenVo refreshTokenEntity = RefreshTokenVo.builder()
                .userId(userId)
                .token(hashToken(refreshToken)) // 원문 대신 해시를 저장
                .issuedAt(now)
                .expiresAt(expiresAt)
                .isRevoked(false)
                .ipAddress(ipAddress)
                .userAgent(userAgent)
                .build();
            refreshTokenRepository.save(refreshTokenEntity);
        } catch (Exception e) {
            // DB 저장이 실패하면 Redis 가 비었을 때 갱신이 실패한다. 반드시 로그로 남긴다.
            log.error("refresh token DB save failed for userId {}: {}", userId, e.getMessage());
        }

        if (redisReachability.isOpen()) {
            return; // Redis 를 건너뛰는 중. DB 에는 이미 저장했다.
        }
        try {
            redisTemplate.opsForValue()
                .set(userId + ":refreshToken", refreshToken, Duration.ofDays(REFRESH_TOKEN_EXPIRATION_DAYS));
            redisReachability.markUp();
            log.info("refresh token saved for userId: {}", userId);
        } catch (Exception e) {
            redisReachability.markDown(e);
            log.warn("refresh token Redis save failed (DB fallback will be used) for userId {}: {}", userId, e.getMessage());
        }
    }

    /**
     * 리프레시 토큰이 이 사용자에게 발급된 유효한 토큰인지 확인한다.
     * Redis 에 있으면 바로 통과, 없으면 DB 에서 해시로 찾는다.
     */
    public boolean isRefreshTokenValid(String userId, String refreshToken) {
        if (userId == null || refreshToken == null) {
            return false;
        }
        if (refreshToken.equals(getRefreshToken(userId))) {
            return true;
        }

        try {
            LocalDateTime now = LocalDateTime.now();
            return refreshTokenRepository
                .findFirstByUserIdAndTokenOrderByIdDesc(userId, hashToken(refreshToken))
                .filter(t -> t.getExpiresAt().isAfter(now))
                .filter(t -> !t.isRevoked()
                    || (t.getRevokedAt() != null
                        && t.getRevokedAt().isAfter(now.minusSeconds(ROTATED_TOKEN_GRACE_SECONDS))))
                .isPresent();
        } catch (Exception e) {
            log.error("refresh token DB lookup failed for userId {}: {}", userId, e.getMessage());
            return false;
        }
    }

    /** 갱신 성공 시 새 토큰을 저장하고 방금 쓴 옛 토큰은 무효화한다(유예 시간 동안은 통과). */
    public void rotateRefreshToken(String userId, String oldRefreshToken, String newRefreshToken) {
        saveRefreshToken(userId, newRefreshToken);
        try {
            refreshTokenRepository
                .findFirstByUserIdAndTokenAndIsRevokedFalseOrderByIdDesc(userId, hashToken(oldRefreshToken))
                .ifPresent(t -> {
                    t.setRevoked(true);
                    t.setRevokedAt(LocalDateTime.now());
                    refreshTokenRepository.save(t);
                });
        } catch (Exception e) {
            log.warn("old refresh token revoke failed for userId {}: {}", userId, e.getMessage());
        }
    }

    /**
     * 이 사용자의 리프레시 토큰을 전부 끊는다(비밀번호 초기화용). 트랜잭션 안에서 불러야 한다.
     * DB 실패는 그대로 던져 비밀번호 변경까지 되돌린다 — 바뀐 줄 알았는데 옛 세션이 살아 있으면 안 된다.
     */
    public void revokeAllRefreshTokens(String userId) {
        refreshTokenRepository.revokeAllByUserId(userId, LocalDateTime.now());
        try {
            // 검증이 Redis 를 먼저 보므로 캐시도 지워야 한다. 드문 작업이라 차단기가 열려 있어도 한 번은 시도한다.
            redisTemplate.delete(userId + ":refreshToken");
        } catch (Exception e) {
            log.warn("refresh token Redis delete failed for userId {}: {}", userId, e.getMessage());
        }
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public String getRefreshToken(String userId) {
        if (redisReachability.isOpen()) {
            return null; // DB 검증으로 넘어간다.
        }
        try {
            // 예전엔 같은 키를 두 번 GET 했다. 한 번이면 된다.
            Object token = redisTemplate.opsForValue().get(userId + ":refreshToken");
            redisReachability.markUp();
            return (String) token;
        } catch (Exception e) {
            redisReachability.markDown(e);
            return null;
        }
    }
}

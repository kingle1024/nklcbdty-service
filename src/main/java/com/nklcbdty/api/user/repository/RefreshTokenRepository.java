package com.nklcbdty.api.user.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.nklcbdty.api.user.vo.RefreshTokenVo;

public interface RefreshTokenRepository extends JpaRepository<RefreshTokenVo, Long> {

    /** 검증용: 이 사용자에게 이 토큰(해시)이 발급된 적 있는지. 회전 직후 재검증을 위해 무효화된 행도 찾는다. */
    Optional<RefreshTokenVo> findFirstByUserIdAndTokenOrderByIdDesc(String userId, String token);

    /** 회전용: 방금 쓴 옛 토큰 중 아직 무효화되지 않은 행. */
    Optional<RefreshTokenVo> findFirstByUserIdAndTokenAndIsRevokedFalseOrderByIdDesc(String userId, String token);

    /**
     * 비밀번호 초기화용. 회전 직후 유예(60초)로도 통과하지 못하게 만료 시각까지 당긴다.
     * 방금 회전된 행도 유예로 살아 있을 수 있어 이미 무효화된 행까지 만료시킨다.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE RefreshTokenVo t SET t.isRevoked = true, t.revokedAt = :now, t.expiresAt = :now"
        + " WHERE t.userId = :userId AND t.expiresAt > :now")
    int revokeAllByUserId(@Param("userId") String userId, @Param("now") LocalDateTime now);
}

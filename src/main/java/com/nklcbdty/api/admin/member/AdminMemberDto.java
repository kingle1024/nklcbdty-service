package com.nklcbdty.api.admin.member;

import java.time.LocalDateTime;

/**
 * 관리자 회원 목록 한 줄.
 *
 * @param accountId     local_account 의 PK. 비밀번호가 없는(카카오 전용) 회원이면 null
 * @param loginId       비밀번호 로그인에 넣는 아이디. 프로필 이메일과 다를 수 있다(예: ejy1024)
 * @param lastTokenDts  마지막 토큰 발급 시각(로그인 또는 자동 갱신)
 */
public record AdminMemberDto(
    String userId,
    String nickname,
    String email,
    Long accountId,
    String loginId,
    LocalDateTime joinedDts,
    LocalDateTime lastTokenDts
) {
}

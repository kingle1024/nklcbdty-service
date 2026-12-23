package com.nklcbdty.api.auth.service;

import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nklcbdty.api.auth.repository.LocalAccountRepository;
import com.nklcbdty.api.auth.vo.LocalAccount;
import com.nklcbdty.api.common.UtilityNklcb;
import com.nklcbdty.api.common.security.AdminEmailPolicy;
import com.nklcbdty.common.user.repository.UserRepository;
import com.nklcbdty.common.vo.UserVo;

import lombok.extern.slf4j.Slf4j;

/**
 * 자체 회원가입/로그인(이메일+비밀번호).
 * 카카오 로그인(KakaoController)과 같은 토큰 체계를 쓴다:
 * userId 로 access/refresh JWT 를 발급하고 user 테이블에 프로필 행을 만든다.
 * 카카오 사용자는 "kakao@{id}", 자체 가입 사용자는 "local@{id}" userId 를 갖는다.
 */
@Slf4j
@Service
public class LocalAuthService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 64;
    private static final int MAX_NICKNAME_LENGTH = 50;

    private final LocalAccountRepository localAccountRepository;
    private final UserRepository userRepository;
    private final TokenService tokenService;
    private final UtilityNklcb utilityNklcb;
    private final AdminEmailPolicy adminEmailPolicy;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public LocalAuthService(LocalAccountRepository localAccountRepository, UserRepository userRepository,
                            TokenService tokenService, UtilityNklcb utilityNklcb,
                            AdminEmailPolicy adminEmailPolicy) {
        this.localAccountRepository = localAccountRepository;
        this.userRepository = userRepository;
        this.tokenService = tokenService;
        this.utilityNklcb = utilityNklcb;
        this.adminEmailPolicy = adminEmailPolicy;
    }

    /**
     * 회원가입. 성공하면 바로 로그인 상태가 되도록 토큰까지 발급해 돌려준다.
     */
    @Transactional
    public AuthResult signup(String email, String rawPassword, String nickname) {
        String normalizedEmail = normalizeEmail(email);
        validatePassword(rawPassword);

        // 이메일 인증 절차가 없다. 관리자 이메일이 아직 가입돼 있지 않으면 아무나 그 주소로 가입해
        // 관리자 권한을 가져갈 수 있으므로, 관리자 이메일은 자체 회원가입 자체를 막는다.
        if (adminEmailPolicy.isAdminEmail(normalizedEmail)) {
            throw new IllegalArgumentException("이 이메일로는 회원가입할 수 없습니다.");
        }

        if (localAccountRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalArgumentException("이미 가입된 이메일입니다.");
        }

        LocalAccount account = new LocalAccount();
        account.setEmail(normalizedEmail);
        account.setPasswordHash(passwordEncoder.encode(rawPassword));
        // 최종 userId(local@{id})는 PK 가 정해져야 알 수 있다.
        // NOT NULL/UNIQUE 제약을 지키기 위해 임시값으로 INSERT 한 뒤 확정한다.
        // (이메일을 임시값에 쓰면 user_id VARCHAR(100) 을 넘길 수 있어 길이가 고정된 UUID 를 쓴다)
        account.setUserId(LocalAccount.USER_ID_PREFIX + "tmp:" + UUID.randomUUID());
        try {
            account = localAccountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException e) {
            // existsByEmail 확인과 INSERT 사이에 같은 이메일이 들어온 경우(UNIQUE 위반)
            throw new IllegalArgumentException("이미 가입된 이메일입니다.");
        }
        account.setUserId(LocalAccount.USER_ID_PREFIX + account.getId());
        account = localAccountRepository.save(account);

        // 카카오 로그인과 공유하는 user 테이블에 프로필 행 생성
        String resolvedNickname = resolveNickname(nickname, normalizedEmail);
        userRepository.save(UserVo.builder()
            .userId(account.getUserId())
            .username(resolvedNickname)
            .email(normalizedEmail)
            .build());

        log.info("[LocalAuth] 회원가입 userId={}", account.getUserId());
        return issueTokens(account.getUserId(), resolvedNickname, false);
    }

    /**
     * 로그인. 이메일/비밀번호 검증 후 카카오 로그인과 동일한 형태의 토큰을 발급한다.
     * 실패 사유(이메일 없음/비밀번호 불일치)는 구분해 알려주지 않는다.
     *
     * 로그인은 이메일 형식을 검사하지 않는다. 가입은 이메일로만 받지만, 운영에서 계정의 로그인 아이디를
     * 짧은 아이디(예: ejy1024)로 바꿔 쓰는 경우가 있어서다. 저장된 값과 그대로 대조하므로 형식 검사는 필요 없다.
     */
    public AuthResult login(String email, String rawPassword) {
        if (email == null || email.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("아이디(이메일)와 비밀번호를 입력해주세요.");
        }

        Optional<LocalAccount> found = localAccountRepository.findByEmail(email.trim().toLowerCase());
        if (found.isEmpty() || !passwordEncoder.matches(rawPassword, found.get().getPasswordHash())) {
            throw new IllegalArgumentException("이메일 또는 비밀번호가 올바르지 않습니다.");
        }

        LocalAccount account = found.get();
        UserVo user = userRepository.findByUserId(account.getUserId());
        String nickname = user != null ? user.getUsername() : localPart(account.getEmail());
        // 로그인 아이디가 이메일이 아니게 바뀐 계정도 프로필 이메일이 관리자면 관리자다.
        // (토큰 갱신도 프로필 이메일로 판정하므로 같은 기준이다)
        boolean admin = adminEmailPolicy.isAdminEmail(account.getEmail())
            || (user != null && adminEmailPolicy.isAdminEmail(user.getEmail()));

        if (admin && user != null && (user.getEmail() == null || user.getEmail().isBlank())) {
            // 토큰 갱신 때는 user 테이블의 이메일로 관리자 여부를 다시 판정한다.
            // 이메일 없이 만들어진 옛 프로필이면 여기서 채워 둬야 1시간 뒤 갱신에서 관리자가 풀리지 않는다.
            user.setEmail(account.getEmail());
            userRepository.save(user);
        }

        return issueTokens(account.getUserId(), nickname, admin);
    }

    /**
     * 관리자의 비밀번호 초기화. 예전 비밀번호로 열어 둔 세션이 남지 않도록 리프레시 토큰도 모두 끊는다.
     * (이미 발급된 access 토큰은 만료될 때까지 최대 1시간 유효하다)
     *
     * @return 로그인 아이디
     */
    @Transactional
    public String resetPassword(Long accountId, String newPassword) {
        validatePassword(newPassword);
        LocalAccount account = localAccountRepository.findById(accountId)
            .orElseThrow(() -> new NoSuchElementException("비밀번호로 로그인하는 계정을 찾을 수 없습니다."));
        account.setPasswordHash(passwordEncoder.encode(newPassword));
        localAccountRepository.saveAndFlush(account);
        tokenService.revokeAllRefreshTokens(account.getUserId());
        return account.getEmail();
    }

    /** 회원가입 화면의 중복 확인용 */
    public boolean emailExists(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        return localAccountRepository.existsByEmail(email.trim().toLowerCase());
    }

    /** access/refresh 토큰 발급 + refresh 저장. 카카오 로그인과 같은 흐름. */
    private AuthResult issueTokens(String userId, String nickname, boolean admin) {
        String accessToken = admin
            ? utilityNklcb.generateAdminUserToken(userId, nickname)
            : utilityNklcb.generateToken(userId, false);
        String refreshToken = utilityNklcb.generateToken(userId, true);
        tokenService.saveRefreshToken(userId, refreshToken);
        return new AuthResult(accessToken, refreshToken, userId, nickname, admin);
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("이메일을 입력해주세요.");
        }
        String normalized = email.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("이메일 형식이 올바르지 않습니다.");
        }
        return normalized;
    }

    private void validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("비밀번호를 입력해주세요.");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH || rawPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                "비밀번호는 " + MIN_PASSWORD_LENGTH + "~" + MAX_PASSWORD_LENGTH + "자로 입력해주세요.");
        }
    }

    private String resolveNickname(String nickname, String email) {
        String name = nickname == null ? null : nickname.trim();
        if (name == null || name.isEmpty()) {
            name = localPart(email);
        }
        if (name.length() > MAX_NICKNAME_LENGTH) {
            throw new IllegalArgumentException("닉네임은 " + MAX_NICKNAME_LENGTH + "자 이하로 입력해주세요.");
        }
        return name;
    }

    /** 이메일의 @ 앞부분 */
    private String localPart(String email) {
        int at = email.indexOf('@');
        return at > 0 ? email.substring(0, at) : email;
    }

    /** 로그인/회원가입 결과. 응답 형태는 kakaoLogin 과 맞춘다. admin 이면 프론트가 관리자 메뉴를 띄운다. */
    public record AuthResult(String token, String refreshToken, String userId, String nickname, boolean admin) {
    }
}

package com.nklcbdty.api.admin.member;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.nklcbdty.api.auth.service.LocalAuthService;

/** 관리자 화면의 회원 목록과 비밀번호 초기화 */
@Service
public class AdminMemberService {

    static final int TEMP_PASSWORD_LENGTH = 12;
    /** 옮겨 적을 때 헷갈리는 글자(0/O, 1/l/I)는 뺐다. */
    private static final String TEMP_PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";

    /**
     * user(프로필)가 기준이고, 프로필 없이 남은 local_account 도 로그인은 되므로 함께 보여준다.
     */
    private static final String LIST_SQL =
        "SELECT m.*, (SELECT MAX(r.issued_at) FROM refresh_tokens r WHERE r.user_id = m.user_id) AS last_token_dts"
            + " FROM ("
            + "  SELECT u.user_id, u.username, u.email, a.id AS account_id, a.email AS login_id,"
            + "         COALESCE(u.insert_dts, a.insert_dts) AS joined_dts"
            + "    FROM `user` u LEFT JOIN local_account a ON a.user_id = u.user_id"
            + "  UNION ALL"
            + "  SELECT a.user_id, NULL, NULL, a.id, a.email, a.insert_dts"
            + "    FROM local_account a"
            + "   WHERE NOT EXISTS (SELECT 1 FROM `user` u WHERE u.user_id = a.user_id)"
            + " ) m"
            + " ORDER BY last_token_dts IS NULL, last_token_dts DESC, m.user_id";

    private final JdbcTemplate jdbcTemplate;
    private final LocalAuthService localAuthService;
    private final SecureRandom random = new SecureRandom();

    public AdminMemberService(JdbcTemplate jdbcTemplate, LocalAuthService localAuthService) {
        this.jdbcTemplate = jdbcTemplate;
        this.localAuthService = localAuthService;
    }

    public List<AdminMemberDto> list() {
        return jdbcTemplate.query(LIST_SQL, (rs, i) -> new AdminMemberDto(
            rs.getString("user_id"),
            rs.getString("username"),
            rs.getString("email"),
            rs.getObject("account_id", Long.class),
            rs.getString("login_id"),
            toLocal(rs.getTimestamp("joined_dts")),
            toLocal(rs.getTimestamp("last_token_dts"))
        ));
    }

    /**
     * @param newPassword 비어 있으면 임시 비밀번호를 만든다
     */
    public ResetResult resetPassword(Long accountId, String newPassword) {
        boolean generated = newPassword == null || newPassword.isBlank();
        String password = generated ? generateTemporaryPassword() : newPassword;
        String loginId = localAuthService.resetPassword(accountId, password);
        // 관리자가 직접 정한 비밀번호는 이미 알고 있으므로 응답에 되돌려주지 않는다.
        return new ResetResult(loginId, generated ? password : null);
    }

    private String generateTemporaryPassword() {
        StringBuilder sb = new StringBuilder(TEMP_PASSWORD_LENGTH);
        for (int i = 0; i < TEMP_PASSWORD_LENGTH; i++) {
            sb.append(TEMP_PASSWORD_CHARS.charAt(random.nextInt(TEMP_PASSWORD_CHARS.length())));
        }
        return sb.toString();
    }

    private static LocalDateTime toLocal(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    /** temporaryPassword 는 이 응답에서 한 번만 볼 수 있다(DB 에는 해시만 남는다). 직접 정했으면 null. */
    public record ResetResult(String loginId, String temporaryPassword) {
    }
}

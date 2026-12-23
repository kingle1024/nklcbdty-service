package com.nklcbdty.api.admin.member;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.extern.slf4j.Slf4j;

/**
 * 회원 관리. /api/admin/** 이므로 AuthFilter 가 ADMIN 토큰을 요구한다.
 * - GET  /api/admin/members                            : 회원 목록
 * - POST /api/admin/members/{accountId}/reset-password : 비밀번호 초기화
 */
@Slf4j
@RestController
@RequestMapping("/api/admin/members")
public class AdminMemberController {

    private final AdminMemberService adminMemberService;

    public AdminMemberController(AdminMemberService adminMemberService) {
        this.adminMemberService = adminMemberService;
    }

    @GetMapping
    public ResponseEntity<List<AdminMemberDto>> list() {
        return ResponseEntity.ok(adminMemberService.list());
    }

    @PostMapping("/{accountId}/reset-password")
    public ResponseEntity<?> resetPassword(
        @PathVariable Long accountId,
        @RequestBody(required = false) PasswordResetRequest request,
        @RequestAttribute(name = "adminUsername", required = false) String adminUsername
    ) {
        try {
            AdminMemberService.ResetResult result =
                adminMemberService.resetPassword(accountId, request == null ? null : request.getNewPassword());
            log.info("[AdminMember] 비밀번호 초기화 accountId={} by={}", accountId, adminUsername);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(404).body(Map.of("status", "error", "message", e.getMessage()));
        }
    }
}

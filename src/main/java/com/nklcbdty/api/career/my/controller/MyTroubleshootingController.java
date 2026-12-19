package com.nklcbdty.api.career.my.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.nklcbdty.api.career.my.service.MyTroubleshootingService;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteDetailDto;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteRequest;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 마이페이지 "내 경력" 안의 트러블슈팅 기록. 메뉴를 나누지 않고 경력 화면 한곳에서 함께 다룬다.
 *
 * <ul>
 *   <li>GET    /api/my-career/troubleshooting      — 내 기록 전부(본문 포함), 최근 발생일부터</li>
 *   <li>POST   /api/my-career/troubleshooting      — 추가</li>
 *   <li>PUT    /api/my-career/troubleshooting/{id} — 수정</li>
 *   <li>DELETE /api/my-career/troubleshooting/{id} — 삭제</li>
 * </ul>
 *
 * <p>요청·응답 모양은 관리자 기록({@code /api/admin/troubleshooting})과 같다(slug 만 없다).
 * 목록이 본문까지 주는 것은 화면의 '전체 복사' 가 경력과 함께 한 번에 텍스트로 만들기 때문이다.
 *
 * <p>{@link MyCareerController} 와 마찬가지로 {@code AllowedPaths} 에 없다 — 유효한 토큰이 필요하고,
 * 사용자는 AuthFilter 가 넣은 {@code userId} 로 구분한다. 400·404 는 {@code CareerExceptionHandler} 가 맡는다.
 */
@RestController
@RequestMapping("/api/my-career/troubleshooting")
public class MyTroubleshootingController {

    private final MyTroubleshootingService service;

    public MyTroubleshootingController(MyTroubleshootingService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<?> list(HttpServletRequest httpRequest) {
        List<TroubleshootingNoteDetailDto> notes = service.findAll(userId(httpRequest));
        return ResponseEntity.ok(Map.of("notes", notes, "count", notes.size()));
    }

    @PostMapping
    public ResponseEntity<TroubleshootingNoteDetailDto> create(@RequestBody TroubleshootingNoteRequest request,
                                                               HttpServletRequest httpRequest) {
        return ResponseEntity.ok(service.create(userId(httpRequest), request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<TroubleshootingNoteDetailDto> update(@PathVariable Long id,
                                                               @RequestBody TroubleshootingNoteRequest request,
                                                               HttpServletRequest httpRequest) {
        return ResponseEntity.ok(service.update(userId(httpRequest), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id, HttpServletRequest httpRequest) {
        service.delete(userId(httpRequest), id);
        return ResponseEntity.ok(Map.of("status", "deleted", "id", id));
    }

    /** 경로가 공개 목록에 잘못 올라가도 남의 기록이 섞이지 않게 401 로 막는다 */
    private String userId(HttpServletRequest request) {
        Object userId = request.getAttribute("userId");
        if (userId == null || userId.toString().isBlank()) {
            throw new MyCareerController.UnauthorizedException();
        }
        return userId.toString();
    }

    @ExceptionHandler(MyCareerController.UnauthorizedException.class)
    public ResponseEntity<Map<String, String>> handleUnauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(Map.of("status", "error", "message", "로그인이 필요합니다."));
    }
}

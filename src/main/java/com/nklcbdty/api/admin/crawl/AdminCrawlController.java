package com.nklcbdty.api.admin.crawl;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 크롤 재실행·현황. /api/admin/** 이므로 AuthFilter 가 ADMIN 토큰을 요구한다.
 *
 * <p>실행 요청은 큐에 넣고 202 로 바로 돌려준다. 끝났는지는 GET /status 로 본다.</p>
 */
@RestController
@RequestMapping("/api/admin/crawl")
public class AdminCrawlController {

    private final AdminCrawlService adminCrawlService;

    public AdminCrawlController(AdminCrawlService adminCrawlService) {
        this.adminCrawlService = adminCrawlService;
    }

    @GetMapping("/status")
    public AdminCrawlStatusResponse status() {
        return adminCrawlService.status();
    }

    @PostMapping("/all")
    public ResponseEntity<Map<String, Object>> runAll(HttpServletRequest request) {
        List<String> queued = adminCrawlService.enqueueAll(adminUsername(request));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("queued", queued));
    }

    @PostMapping("/{companyCd}")
    public ResponseEntity<Map<String, Object>> run(@PathVariable String companyCd, HttpServletRequest request) {
        try {
            boolean queued = adminCrawlService.enqueue(companyCd, adminUsername(request));
            if (!queued) {
                // 5xx 로 내리면 CloudType 이 CORS 헤더를 지워 문구가 화면까지 못 간다 — 4xx 로.
                return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "이미 대기 중이거나 실행 중입니다."));
            }
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Map.of("queued", List.of(companyCd.toUpperCase())));
        } catch (AdminCrawlService.UnknownCompanyException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    private static String adminUsername(HttpServletRequest request) {
        Object name = request.getAttribute("adminUsername");
        return name == null ? null : name.toString();
    }
}

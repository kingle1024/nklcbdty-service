package com.nklcbdty.api.troubleshooting.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteRequest;

/**
 * 트러블슈팅 입력값을 검사하고 저장할 모양으로 정리한 결과.
 *
 * <p>관리자 기록({@code troubleshooting_note})과 마이페이지 기록({@code my_troubleshooting_note})이
 * 같은 요청 모양({@link TroubleshootingNoteRequest})을 받으므로 검사도 한 곳에서 한다
 * (경력의 {@code CareerInput} 과 같은 방식). 잘못된 값은 {@link IllegalArgumentException} — 400.
 *
 * <p>필수 칸은 save-troubleshooting 스킬과 같다: 발생일·프로젝트·제목·증상·원인·해결.
 * 본문은 앞뒤 공백만 걷고 손대지 않는다(에러 메시지 원문이 검색 키).
 */
public record TroubleshootingInput(
    LocalDate occurredOn,
    String project,
    String component,
    String title,
    String severity,
    String errorCode,
    String symptom,
    String rootCause,
    String resolution,
    String verification,
    String prevention,
    String lesson,
    String techStack,
    String tags,
    String referenceLinks
) {

    private static final Set<String> SEVERITIES = Set.of("low", "medium", "high", "critical");

    public static TroubleshootingInput of(TroubleshootingNoteRequest r) {
        if (r == null) {
            throw new IllegalArgumentException("요청 내용이 비어 있습니다.");
        }
        if (r.getOccurredOn() == null) {
            throw new IllegalArgumentException("발생일을 입력해 주세요.");
        }
        String severity = trimToNull(r.getSeverity());
        if (severity != null) {
            severity = severity.toLowerCase();
            if (!SEVERITIES.contains(severity)) {
                throw new IllegalArgumentException("심각도는 low·medium·high·critical 중 하나여야 합니다.");
            }
        }
        return new TroubleshootingInput(
            r.getOccurredOn(),
            limit(required(r.getProject(), "프로젝트"), 100, "프로젝트"),
            limit(trimToNull(r.getComponent()), 200, "구성요소"),
            limit(required(r.getTitle(), "제목"), 300, "제목"),
            severity,
            limit(trimToNull(r.getErrorCode()), 50, "에러 코드"),
            required(r.getSymptom(), "증상"),
            required(r.getRootCause(), "원인"),
            required(r.getResolution(), "해결"),
            trimToNull(r.getVerification()),
            trimToNull(r.getPrevention()),
            trimToNull(r.getLesson()),
            limit(joinComma(r.getTechStack(), false), 300, "기술"),
            limit(joinComma(r.getTags(), true), 300, "태그"),
            joinLines(r.getReferenceLinks())
        );
    }

    /**
     * 본문 칸(TEXT, 64KB)마다 글자 수 상한을 건다. 관리자 기록은 스킬이 긴 로그를 그대로 넣어 두기도 해서
     * 걸지 않고, 누구나 쓰는 마이페이지 쪽만 건다.
     */
    public TroubleshootingInput requireTextAtMost(int max) {
        limit(symptom, max, "증상");
        limit(rootCause, max, "원인");
        limit(resolution, max, "해결");
        limit(verification, max, "검증");
        limit(prevention, max, "재발 방지");
        limit(lesson, max, "교훈");
        limit(referenceLinks, max, "참고 링크");
        return this;
    }

    private static String required(String value, String label) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            throw new IllegalArgumentException(label + "을(를) 입력해 주세요.");
        }
        return trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String limit(String value, int max, String label) {
        if (value != null && value.length() > max) {
            throw new IllegalArgumentException(label + "은(는) " + max + "자 이하로 입력해 주세요.");
        }
        return value;
    }

    private static String joinLines(List<String> items) {
        if (items == null) {
            return null;
        }
        String joined = items.stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.joining("\n"));
        return joined.isEmpty() ? null : joined;
    }

    /** 쉼표로 잇는다. 태그는 필터가 소문자·공백 없는 값으로 맞추므로 kebab-case 로 바꾼다 */
    private static String joinComma(List<String> items, boolean kebab) {
        if (items == null) {
            return null;
        }
        String joined = items.stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .map(s -> kebab ? s.toLowerCase().replaceAll("\\s+", "-") : s)
            .distinct()
            .collect(Collectors.joining(", "));
        return joined.isEmpty() ? null : joined;
    }
}

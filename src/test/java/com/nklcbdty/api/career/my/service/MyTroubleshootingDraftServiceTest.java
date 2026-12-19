package com.nklcbdty.api.career.my.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.nklcbdty.api.career.my.dto.MyTroubleshootingDraftResponse;
import com.nklcbdty.api.career.my.dto.TroubleshootingDraft;
import com.nklcbdty.api.resumereview.service.GeminiJsonClient;
import com.nklcbdty.api.resumereview.service.ResumeReviewException;
import com.nklcbdty.api.resumereview.service.ReviewDocumentExtractor;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteDetailDto;

/** AI 답을 다듬고, 빈 필수 칸을 지어내지 않고 missing 으로 알리는지, 한도를 경력과 같이 쓰는지 고정한다 */
class MyTroubleshootingDraftServiceTest {

    private static final String ME = "local@1";
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-19T03:00:00Z"), ZoneOffset.UTC);

    private GeminiJsonClient gemini;
    private MyTroubleshootingService notes;
    private MyCareerDraftService careerDraft;
    private MyTroubleshootingDraftService service;

    @BeforeEach
    void setUp() {
        gemini = mock(GeminiJsonClient.class);
        notes = mock(MyTroubleshootingService.class);
        when(notes.findAll(ME)).thenReturn(List.of());
        MyCareerService career = mock(MyCareerService.class);
        when(career.findAll(anyString())).thenReturn(List.of());
        careerDraft = new MyCareerDraftService(gemini, new ReviewDocumentExtractor(), career, NOW);
        service = new MyTroubleshootingDraftService(gemini, careerDraft, notes, NOW);
    }

    @Test
    void 답을_다듬고_빈_필수칸은_missing_으로_남긴다() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", """
            {"notes":[
              {"occurredOn":"2026.03.02","project":"결제","title":"커넥션 풀 고갈로 500","severity":"HIGH",
               "symptom":"HikariPool-1 - Connection is not available","rootCause":"긴 트랜잭션","resolution":"분리",
               "tags":["db"],"referenceLinks":["PR: https://example.com/1"]},
              {"occurredOn":"2027-01-01","project":null,"title":"원인 모름","severity":"urgent","symptom":"느림"},
              {"title":null,"symptom":"제목 없음"}
            ]}"""));

        MyTroubleshootingDraftResponse res = service.draft(ME, "장애 메모", null);

        assertEquals(2, res.drafts().size(), "제목 없는 항목은 버린다");
        TroubleshootingDraft full = res.drafts().get(0);
        assertEquals(LocalDate.of(2026, 3, 2), full.getOccurredOn());
        assertEquals("high", full.getSeverity());
        assertTrue(full.getMissing().isEmpty());
        assertEquals(List.of("PR: https://example.com/1"), full.getReferenceLinks());

        TroubleshootingDraft partial = res.drafts().get(1);
        assertNull(partial.getOccurredOn(), "미래 날짜는 잘못 읽은 것으로 본다");
        assertNull(partial.getSeverity(), "모르는 심각도는 비운다");
        assertEquals(List.of("발생일", "프로젝트", "원인", "해결"), partial.getMissing());
    }

    @Test
    void 프롬프트에_오늘_날짜와_원문을_넣는다() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", "{\"notes\":[]}"));
        service.draft(ME, "어제 배포 후 500", null);

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(gemini).generate(prompt.capture());
        assertTrue(prompt.getValue().contains("오늘은 2026-12-19"));
        assertTrue(prompt.getValue().contains("어제 배포 후 500"));
    }

    @Test
    void 같은_제목이_있으면_중복() {
        when(notes.findAll(ME)).thenReturn(List.of(TroubleshootingNoteDetailDto.builder().title("커넥션 풀 고갈").build()));
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m",
            "{\"notes\":[{\"title\":\"커넥션  풀 고갈\"},{\"title\":\"새 장애\"}]}"));

        List<TroubleshootingDraft> drafts = service.draft(ME, "x", null).drafts();
        assertTrue(drafts.get(0).isDuplicate());
        assertFalse(drafts.get(1).isDuplicate());
    }

    @Test
    void 빈_입력은_400_AI_실패는_409() {
        assertThrows(IllegalArgumentException.class, () -> service.draft(ME, "  ", null));
        verify(gemini, never()).generate(anyString());

        when(gemini.generate(anyString())).thenThrow(ResumeReviewException.unavailable("busy"));
        MyCareerDraftException e = assertThrows(MyCareerDraftException.class, () -> service.draft(ME, "x", null));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
    }

    @Test
    void 한도는_경력_초안과_같이_센다() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", "{\"notes\":[]}"));
        for (int i = 0; i < MyCareerDraftService.LIMIT_PER_HOUR; i++) {
            careerDraft.acquire(ME);
        }
        MyCareerDraftException e = assertThrows(MyCareerDraftException.class, () -> service.draft(ME, "x", null));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, e.getStatus());
    }
}

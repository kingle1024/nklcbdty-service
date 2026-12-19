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
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import com.nklcbdty.api.career.dto.CareerEntryDto;
import com.nklcbdty.api.career.my.dto.CareerDraft;
import com.nklcbdty.api.career.my.dto.MyCareerDraftResponse;
import com.nklcbdty.api.resumereview.service.GeminiJsonClient;
import com.nklcbdty.api.resumereview.service.ResumeReviewException;
import com.nklcbdty.api.resumereview.service.ReviewDocumentExtractor;

/** AI 답을 믿지 않고 다듬는지, 입력·한도·실패를 4xx 로 돌려주는지 고정한다 */
class MyCareerDraftServiceTest {

    private static final String ME = "local@1";

    private GeminiJsonClient gemini;
    private MyCareerService myCareer;
    private MyCareerDraftService service;

    @BeforeEach
    void setUp() {
        gemini = mock(GeminiJsonClient.class);
        myCareer = mock(MyCareerService.class);
        when(myCareer.findAll(ME)).thenReturn(List.of());
        service = new MyCareerDraftService(gemini, new ReviewDocumentExtractor(), myCareer,
            Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void 붙여넣은_글을_원문으로_넣고_답을_다듬는다() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", """
            {"entries":[
              {"entryType":"company","company":"A사","title":"백엔드 개발자","startedOn":"2022.3","endedOn":null,
               "techStack":["Java","Spring"],"achievements":["응답 50% 단축"]},
              {"entryType":"PROJECT","company":"A사","title":"주문 개편","startedOn":"2023-05","endedOn":"2022-01"},
              {"entryType":"language","title":"TOEIC 900","startedOn":"2021"},
              {"entryType":"company","company":null,"title":null}
            ]}"""));

        MyCareerDraftResponse res = service.draft(ME, "A사 백엔드 2022.03~ 재직중", null);

        assertEquals(3, res.drafts().size(), "제목도 회사도 없는 항목은 버린다");
        CareerDraft company = res.drafts().get(0);
        assertEquals(LocalDate.of(2022, 3, 1), company.getStartedOn());
        assertNull(company.getEndedOn());
        assertEquals(List.of("Java", "Spring"), company.getTechStack());
        CareerDraft project = res.drafts().get(1);
        assertEquals("project", project.getEntryType(), "종류는 소문자로");
        assertNull(project.getEndedOn(), "시작보다 빠른 종료일은 버린다");
        assertEquals("etc", res.drafts().get(2).getEntryType(), "모르는 종류는 etc");
        assertEquals(LocalDate.of(2021, 1, 1), res.drafts().get(2).getStartedOn());
        assertFalse(res.truncated());
    }

    @Test
    void 파일과_글을_같이_읽는다() {
        when(gemini.generate(anyString())).thenAnswer(inv -> {
            String prompt = inv.getArgument(0);
            assertTrue(prompt.contains("붙인 글"));
            assertTrue(prompt.contains("파일 내용"));
            return new GeminiJsonClient.Answer("m", "{\"entries\":[]}");
        });
        MockMultipartFile file = new MockMultipartFile("file", "resume.txt", "text/plain", "파일 내용".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertTrue(service.draft(ME, "붙인 글", file).drafts().isEmpty());
    }

    @Test
    void 아무것도_없으면_400_이고_AI_를_부르지_않는다() {
        assertThrows(IllegalArgumentException.class, () -> service.draft(ME, "   ", null));
        verify(gemini, never()).generate(anyString());
    }

    @Test
    void 이미_저장된_항목은_duplicate_로_표시한다() {
        when(myCareer.findAll(ME)).thenReturn(List.of(
            CareerEntryDto.builder().entryType("company").company("A 사").title("백엔드개발자").build()));
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m",
            "{\"entries\":[{\"entryType\":\"company\",\"company\":\"A사\",\"title\":\"백엔드 개발자\"},"
                + "{\"entryType\":\"company\",\"company\":\"B사\",\"title\":\"백엔드 개발자\"}]}"));

        List<CareerDraft> drafts = service.draft(ME, "x", null).drafts();

        assertTrue(drafts.get(0).isDuplicate());
        assertFalse(drafts.get(1).isDuplicate());
    }

    @Test
    void AI_실패는_409_로_바꾼다() {
        when(gemini.generate(anyString())).thenThrow(ResumeReviewException.unavailable("첨삭하지 못했습니다"));

        MyCareerDraftException e = assertThrows(MyCareerDraftException.class, () -> service.draft(ME, "x", null));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
        assertFalse(e.getMessage().contains("첨삭"));
    }

    @Test
    void 깨진_JSON_도_409() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", "{\"entries\":[{"));
        assertThrows(MyCareerDraftException.class, () -> service.draft(ME, "x", null));
    }

    @Test
    void 한_시간에_정해진_횟수를_넘으면_429() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", "{\"entries\":[]}"));
        for (int i = 0; i < MyCareerDraftService.LIMIT_PER_HOUR; i++) {
            service.draft(ME, "x", null);
        }
        MyCareerDraftException e = assertThrows(MyCareerDraftException.class, () -> service.draft(ME, "x", null));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, e.getStatus());
        // 다른 사용자는 따로 센다
        when(myCareer.findAll("other")).thenReturn(List.of());
        service.draft("other", "x", null);
    }

    @Test
    void 긴_원문은_잘라_읽고_truncated_로_알린다() {
        when(gemini.generate(anyString())).thenReturn(new GeminiJsonClient.Answer("m", "{\"entries\":[]}"));
        assertTrue(service.draft(ME, "가".repeat(MyCareerDraftService.MAX_SOURCE_CHARS + 10), null).truncated());
    }

    @Test
    void 날짜는_여러_꼴을_월_1일로_읽는다() {
        assertEquals(LocalDate.of(2023, 4, 1), MyCareerDraftService.month("2023년 4월"));
        assertEquals(LocalDate.of(2023, 4, 1), MyCareerDraftService.month("2023-04-15"));
        assertNull(MyCareerDraftService.month("재직중"));
        assertNull(MyCareerDraftService.month("2023-13"));
        assertNull(MyCareerDraftService.month("1990-2023-04"), "날짜 전체가 한 날짜 꼴이어야 한다");
        assertEquals(LocalDate.of(2023, 4, 1), MyCareerDraftService.month("2023.4."));
    }

    @Test
    void 중복_판정은_칸_경계를_넘나들지_않는다() {
        com.nklcbdty.api.career.my.dto.CareerDraft d = new com.nklcbdty.api.career.my.dto.CareerDraft();
        d.setEntryType("project");
        d.setCompany("A|B");
        d.setTitle("C");
        List<CareerDraft> drafts = new java.util.ArrayList<>(List.of(d));
        MyCareerDraftService.markDuplicates(drafts, List.of(
            CareerEntryDto.builder().entryType("project").company("A").title("B|C").build()));
        assertFalse(drafts.get(0).isDuplicate());
    }

    @Test
    void 응답_본문이_깨지면_409() {
        when(gemini.generate(anyString())).thenThrow(new org.json.JSONException("bad"));
        assertThrows(MyCareerDraftException.class, () -> service.draft(ME, "x", null));
    }
}

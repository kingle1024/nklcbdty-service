package com.nklcbdty.api.career.my;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

import java.util.List;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.nklcbdty.api.career.controller.CareerExceptionHandler;
import com.nklcbdty.api.career.my.controller.MyTroubleshootingController;
import com.nklcbdty.api.career.my.service.MyCareerDraftException;
import com.nklcbdty.api.career.my.service.MyTroubleshootingDraftService;
import com.nklcbdty.api.career.my.service.MyTroubleshootingService;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteDetailDto;

/** 프론트가 의지하는 경로·응답 모양과, 사용자를 모를 때 401 로 막는지를 고정한다 */
class MyTroubleshootingControllerTest {

    private static final String ME = "local@1";

    private MyTroubleshootingService service;
    private MyTroubleshootingDraftService draftService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(MyTroubleshootingService.class);
        draftService = mock(MyTroubleshootingDraftService.class);
        mockMvc = standaloneSetup(new MyTroubleshootingController(service, draftService))
            .setControllerAdvice(new CareerExceptionHandler())
            .build();
    }

    @Test
    void 목록은_notes_와_count_로_온다() throws Exception {
        when(service.findAll(ME)).thenReturn(List.of(TroubleshootingNoteDetailDto.builder().id(3L).title("장애").build()));

        mockMvc.perform(get("/api/my-career/troubleshooting").requestAttr("userId", ME))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.count").value(1))
            .andExpect(jsonPath("$.notes[0].title").value("장애"));
    }

    @Test
    void 사용자를_모르면_401() throws Exception {
        mockMvc.perform(get("/api/my-career/troubleshooting"))
            .andExpect(status().isUnauthorized());
        verify(service, never()).findAll(anyString());
    }

    @Test
    void 남의_기록_수정은_404() throws Exception {
        when(service.update(eq(ME), eq(9L), any())).thenThrow(new NoSuchElementException("없음"));

        mockMvc.perform(put("/api/my-career/troubleshooting/9").requestAttr("userId", ME)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("없음"));
    }

    @Test
    void 검사_실패는_400_과_메시지() throws Exception {
        when(service.update(eq(ME), eq(1L), any())).thenThrow(new IllegalArgumentException("증상을(를) 입력해 주세요."));

        mockMvc.perform(put("/api/my-career/troubleshooting/1").requestAttr("userId", ME)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("증상을(를) 입력해 주세요."));
    }

    @Test
    void 삭제() throws Exception {
        mockMvc.perform(delete("/api/my-career/troubleshooting/5").requestAttr("userId", ME))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("deleted"));
        verify(service).delete(ME, 5L);
    }

    @Test
    void AI_초안은_multipart_로_받고_한도초과는_429_와_사유() throws Exception {
        when(draftService.draft(eq(ME), eq("장애 메모"), any())).thenThrow(MyCareerDraftException.tooMany("한 시간에 10번까지"));

        mockMvc.perform(multipart("/api/my-career/troubleshooting/draft").param("text", "장애 메모").requestAttr("userId", ME))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.message").value("한 시간에 10번까지"));
    }

    @Test
    void AI_초안도_사용자를_모르면_401() throws Exception {
        mockMvc.perform(multipart("/api/my-career/troubleshooting/draft").param("text", "x"))
            .andExpect(status().isUnauthorized());
        verify(draftService, never()).draft(anyString(), anyString(), any());
    }
}

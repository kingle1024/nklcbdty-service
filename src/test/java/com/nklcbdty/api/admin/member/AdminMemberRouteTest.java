package com.nklcbdty.api.admin.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

import java.util.NoSuchElementException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.nklcbdty.api.auth.service.LocalAuthService;

/** 비밀번호 초기화 요청 해석과 응답 모양. 화면은 message 와 temporaryPassword 를 그대로 쓴다. */
class AdminMemberRouteTest {

    private LocalAuthService localAuthService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        localAuthService = mock(LocalAuthService.class);
        mockMvc = standaloneSetup(
            new AdminMemberController(new AdminMemberService(mock(JdbcTemplate.class), localAuthService))).build();
    }

    @Test
    @DisplayName("본문이 없으면 임시 비밀번호를 만들어 저장한 값 그대로 돌려준다")
    void generatesTemporaryPassword() throws Exception {
        when(localAuthService.resetPassword(eq(3L), any())).thenReturn("ejy1024");

        String body = mockMvc.perform(post("/api/admin/members/3/reset-password"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loginId").value("ejy1024"))
            .andReturn().getResponse().getContentAsString();

        ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
        verify(localAuthService).resetPassword(eq(3L), password.capture());
        assertThat(password.getValue()).hasSize(AdminMemberService.TEMP_PASSWORD_LENGTH);
        assertThat(body).contains("\"temporaryPassword\":\"" + password.getValue() + "\"");
    }

    @Test
    @DisplayName("직접 정한 비밀번호는 응답에 싣지 않는다")
    void doesNotEchoChosenPassword() throws Exception {
        when(localAuthService.resetPassword(3L, "chosen-password")).thenReturn("ejy1024");

        mockMvc.perform(post("/api/admin/members/3/reset-password")
                .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"chosen-password\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.temporaryPassword").isEmpty());
    }

    @Test
    @DisplayName("규칙에 안 맞으면 400, 없는 계정이면 404 와 메시지")
    void errors() throws Exception {
        when(localAuthService.resetPassword(3L, "short")).thenThrow(new IllegalArgumentException("짧습니다"));
        when(localAuthService.resetPassword(eq(9L), any())).thenThrow(new NoSuchElementException("없습니다"));

        mockMvc.perform(post("/api/admin/members/3/reset-password")
                .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"short\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("짧습니다"));
        mockMvc.perform(post("/api/admin/members/9/reset-password"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("없습니다"));
    }
}

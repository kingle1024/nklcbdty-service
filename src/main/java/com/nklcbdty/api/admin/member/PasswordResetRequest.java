package com.nklcbdty.api.admin.member;

import lombok.Data;

/** 비밀번호 초기화 요청. newPassword 를 비우면 서버가 임시 비밀번호를 만든다. */
@Data
public class PasswordResetRequest {

    private String newPassword;
}

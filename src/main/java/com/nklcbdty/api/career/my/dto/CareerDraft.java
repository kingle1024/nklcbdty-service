package com.nklcbdty.api.career.my.dto;

import com.nklcbdty.api.career.dto.CareerEntryRequest;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 가 원문에서 뽑은 경력 항목 하나. 저장 요청({@link CareerEntryRequest})과 같은 모양이라
 * 화면은 고친 뒤 그대로 {@code POST /api/my-career} 로 보내면 된다.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CareerDraft extends CareerEntryRequest {

    /** 이미 저장된 항목과 종류·회사·제목이 같다. 화면은 기본으로 선택을 풀어 둔다 */
    private boolean duplicate;
}

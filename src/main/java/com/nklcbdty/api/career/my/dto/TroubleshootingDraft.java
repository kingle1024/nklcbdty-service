package com.nklcbdty.api.career.my.dto;

import java.util.ArrayList;
import java.util.List;

import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteRequest;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 가 원문에서 뽑은 트러블슈팅 기록 하나. 저장 요청({@link TroubleshootingNoteRequest})과 같은 모양이라
 * 화면은 그대로 {@code POST /api/my-career/troubleshooting} 로 보내면 된다.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class TroubleshootingDraft extends TroubleshootingNoteRequest {

    /** 이미 저장된 기록과 제목이 같다. 화면은 기본으로 선택을 풀어 둔다 */
    private boolean duplicate;

    /**
     * 원문에서 못 찾은 필수 칸(예: "발생일", "원인"). 비어 있지 않으면 바로 저장하면 400 이 나므로
     * 화면은 '고쳐서 저장' 으로만 보낸다. AI 에게 지어내게 하지 않으려고 빈칸을 그대로 둔다.
     */
    private List<String> missing = new ArrayList<>();
}

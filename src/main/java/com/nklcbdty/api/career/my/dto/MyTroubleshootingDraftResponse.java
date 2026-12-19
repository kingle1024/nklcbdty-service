package com.nklcbdty.api.career.my.dto;

import java.util.List;

/**
 * {@code POST /api/my-career/troubleshooting/draft} 의 응답. 저장은 하지 않았다.
 *
 * @param drafts    원문 순서대로 뽑은 기록. 아무것도 못 찾았으면 빈 목록
 * @param truncated 원문이 길어 앞부분만 읽었다
 * @param model     답한 Gemini 모델
 */
public record MyTroubleshootingDraftResponse(List<TroubleshootingDraft> drafts, boolean truncated, String model) {
}

package com.nklcbdty.api.career.my.service;

import java.util.List;
import java.util.NoSuchElementException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nklcbdty.api.career.my.repository.MyTroubleshootingNoteRepository;
import com.nklcbdty.api.career.my.vo.MyTroubleshootingNote;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteDetailDto;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteRequest;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingTextParts;
import com.nklcbdty.api.troubleshooting.service.TroubleshootingInput;

/**
 * 마이페이지 트러블슈팅 기록 조회·추가·수정·삭제. 언제나 로그인한 사용자 자신의 것만 다룬다.
 *
 * <p>남의 기록 id 로 수정·삭제를 시도해도 "없음"(404)으로 답한다 — 403 은 그 id 가 있다는 사실을 흘린다.
 */
@Service
@Transactional(readOnly = true)
public class MyTroubleshootingService {

    /** 한 사람이 쌓을 수 있는 기록 수. 포트폴리오로는 넉넉하고, 스크립트로 표를 채우는 것은 막는다 */
    static final int MAX_NOTES_PER_USER = 300;

    /** 본문 칸 하나의 상한. TEXT(64KB) 에 utf8mb4 최대 4바이트라 넉넉히 만 자 */
    static final int MAX_TEXT = 10_000;

    private static final String NOT_FOUND = "해당 트러블슈팅 기록을 찾을 수 없습니다.";

    private final MyTroubleshootingNoteRepository repository;

    public MyTroubleshootingService(MyTroubleshootingNoteRepository repository) {
        this.repository = repository;
    }

    public List<TroubleshootingNoteDetailDto> findAll(String userId) {
        return repository.findByUserIdOrderByOccurredOnDescIdDesc(userId).stream()
            .map(MyTroubleshootingService::toDto)
            .toList();
    }

    @Transactional
    public TroubleshootingNoteDetailDto create(String userId, TroubleshootingNoteRequest request) {
        TroubleshootingInput input = TroubleshootingInput.of(request).requireTextAtMost(MAX_TEXT);
        if (repository.countByUserId(userId) >= MAX_NOTES_PER_USER) {
            throw new IllegalArgumentException("트러블슈팅 기록은 " + MAX_NOTES_PER_USER + "건까지 저장할 수 있습니다.");
        }
        MyTroubleshootingNote note = MyTroubleshootingNote.create(userId);
        note.apply(input);
        return toDto(repository.save(note));
    }

    @Transactional
    public TroubleshootingNoteDetailDto update(String userId, Long id, TroubleshootingNoteRequest request) {
        TroubleshootingInput input = TroubleshootingInput.of(request).requireTextAtMost(MAX_TEXT);
        MyTroubleshootingNote note = repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new NoSuchElementException(NOT_FOUND));
        note.apply(input);
        return toDto(repository.saveAndFlush(note));
    }

    @Transactional
    public void delete(String userId, Long id) {
        MyTroubleshootingNote note = repository.findByIdAndUserId(id, userId)
            .orElseThrow(() -> new NoSuchElementException(NOT_FOUND));
        repository.delete(note);
    }

    /** 관리자 기록과 같은 응답 모양 — 화면이 텍스트 만들기·편집 폼을 같이 쓴다. slug 는 없다 */
    static TroubleshootingNoteDetailDto toDto(MyTroubleshootingNote n) {
        return TroubleshootingNoteDetailDto.builder()
            .id(n.getId())
            .occurredOn(n.getOccurredOn())
            .project(n.getProject())
            .component(n.getComponent())
            .title(n.getTitle())
            .severity(n.getSeverity())
            .errorCode(n.getErrorCode())
            .symptom(n.getSymptom())
            .rootCause(n.getRootCause())
            .resolution(n.getResolution())
            .verification(n.getVerification())
            .prevention(n.getPrevention())
            .lesson(n.getLesson())
            .techStack(TroubleshootingTextParts.splitByComma(n.getTechStack()))
            .tags(TroubleshootingTextParts.splitByComma(n.getTags()))
            .referenceLinks(TroubleshootingTextParts.splitLinks(n.getReferenceLinks()))
            .createdAt(n.getCreatedAt())
            .updatedAt(n.getUpdatedAt())
            .build();
    }
}

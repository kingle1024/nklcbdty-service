package com.nklcbdty.api.career.my.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.nklcbdty.api.troubleshooting.service.TroubleshootingInput;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

/**
 * 마이페이지 "내 경력" 안에서 사용자가 직접 적는 트러블슈팅 기록.
 *
 * <p>관리자 기록({@code troubleshooting_note})과 칸은 같지만 표를 나눴다 — 그쪽은 로컬
 * save-troubleshooting 스킬이 slug 로 덮어쓰는 운영자 한 사람의 표이고, 개인 기록이 한 표에 섞여 있으면
 * 조회 조건 하나 빠뜨리는 순간 남의 기록이 나간다({@link MyCareerEntry} 와 같은 이유). slug 도 없다.
 *
 * <p>모든 조회·수정·삭제는 {@link #userId} 로 한정한다.
 */
@Entity
@Table(name = "my_troubleshooting_note")
@Getter
public class MyTroubleshootingNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 토큰 subject 와 같은 값("kakao@{id}" 또는 "local@{id}") */
    @Column(nullable = false)
    private String userId;

    /** 장애 발생일. 기록한 날이 아니다 */
    @Column(nullable = false)
    private LocalDate occurredOn;

    @Column(nullable = false, length = 100)
    private String project;

    @Column(length = 200)
    private String component;

    @Column(nullable = false, length = 300)
    private String title;

    /** low | medium | high | critical */
    @Column(length = 20)
    private String severity;

    @Column(length = 50)
    private String errorCode;

    @Column(columnDefinition = "TEXT")
    private String symptom;

    @Column(columnDefinition = "TEXT")
    private String rootCause;

    @Column(columnDefinition = "TEXT")
    private String resolution;

    @Column(columnDefinition = "TEXT")
    private String verification;

    @Column(columnDefinition = "TEXT")
    private String prevention;

    @Column(columnDefinition = "TEXT")
    private String lesson;

    /** 쉼표 구분 */
    @Column(length = 300)
    private String techStack;

    /** 쉼표 구분 kebab-case */
    @Column(length = 300)
    private String tags;

    /** 한 줄에 하나씩 들어 있는 참고 주소 */
    @Column(columnDefinition = "TEXT")
    private String referenceLinks;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    public static MyTroubleshootingNote create(String userId) {
        MyTroubleshootingNote note = new MyTroubleshootingNote();
        note.userId = userId;
        return note;
    }

    /** 고칠 수 있는 칸을 통째로 바꾼다. 검사·정리는 {@link TroubleshootingInput} 이 끝낸 값이다 */
    public void apply(TroubleshootingInput in) {
        this.occurredOn = in.occurredOn();
        this.project = in.project();
        this.component = in.component();
        this.title = in.title();
        this.severity = in.severity();
        this.errorCode = in.errorCode();
        this.symptom = in.symptom();
        this.rootCause = in.rootCause();
        this.resolution = in.resolution();
        this.verification = in.verification();
        this.prevention = in.prevention();
        this.lesson = in.lesson();
        this.techStack = in.techStack();
        this.tags = in.tags();
        this.referenceLinks = in.referenceLinks();
    }
}

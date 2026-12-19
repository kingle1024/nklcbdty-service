package com.nklcbdty.api.career.my.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.nklcbdty.api.career.my.vo.MyTroubleshootingNote;

public interface MyTroubleshootingNoteRepository extends JpaRepository<MyTroubleshootingNote, Long> {

    /** 한 사용자의 전부. 발생일이 같은 날이 많아 id 로 순서를 못박는다(관리자 목록과 같은 정렬) */
    List<MyTroubleshootingNote> findByUserIdOrderByOccurredOnDescIdDesc(String userId);

    Optional<MyTroubleshootingNote> findByIdAndUserId(Long id, String userId);

    long countByUserId(String userId);
}

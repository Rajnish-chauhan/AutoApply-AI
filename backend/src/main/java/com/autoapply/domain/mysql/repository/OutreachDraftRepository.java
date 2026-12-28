package com.autoapply.domain.mysql.repository;

import com.autoapply.domain.mysql.entity.OutreachDraft;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OutreachDraftRepository extends JpaRepository<OutreachDraft, Long> {

    List<OutreachDraft> findAllByOrderByUpdatedAtDesc();

    Optional<OutreachDraft> findFirstBySuggestionIdOrderByUpdatedAtDesc(Long suggestionId);

    Optional<OutreachDraft> findFirstByContactIdOrderByUpdatedAtDesc(Long contactId);
}

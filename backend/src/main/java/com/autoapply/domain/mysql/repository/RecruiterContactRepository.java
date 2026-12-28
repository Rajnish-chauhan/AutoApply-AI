package com.autoapply.domain.mysql.repository;

import com.autoapply.domain.mysql.entity.RecruiterContact;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RecruiterContactRepository extends JpaRepository<RecruiterContact, Long> {

    Optional<RecruiterContact> findByDedupHash(String dedupHash);

    boolean existsByDedupHash(String dedupHash);

    List<RecruiterContact> findAllByOrderByCreatedAtDesc();
}

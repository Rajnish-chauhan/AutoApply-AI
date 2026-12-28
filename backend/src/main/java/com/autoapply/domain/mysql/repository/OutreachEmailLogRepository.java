package com.autoapply.domain.mysql.repository;

import com.autoapply.domain.mysql.entity.OutreachEmailLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutreachEmailLogRepository extends JpaRepository<OutreachEmailLog, Long> {

    List<OutreachEmailLog> findAllByOrderBySentAtDesc();
}

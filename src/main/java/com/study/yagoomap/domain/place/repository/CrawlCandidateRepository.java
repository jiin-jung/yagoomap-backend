package com.study.yagoomap.domain.place.repository;

import com.study.yagoomap.domain.place.entity.CrawlCandidateEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface CrawlCandidateRepository extends JpaRepository<CrawlCandidateEntity, Long> {

    Optional<CrawlCandidateEntity> findBySourceAndSourceId(String source, String sourceId);

    List<CrawlCandidateEntity> findByStatus(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CrawlCandidateEntity> findLockedById(long id);
}

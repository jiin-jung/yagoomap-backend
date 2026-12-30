package com.study.yagoomap.domain.place.repository;

import com.study.yagoomap.domain.place.entity.ReportEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ReportRepository extends JpaRepository<ReportEntity, Long> {

    @Override
    @EntityGraph(attributePaths = "imageFileNames")
    List<ReportEntity> findAll();

    @EntityGraph(attributePaths = "imageFileNames")
    List<ReportEntity> findByStatus(String status);

    long countByStatus(String status);

    @Query("select coalesce(r.address, '') from ReportEntity r where r.id = :id and r.status = :status")
    Optional<String> findAddressByIdAndStatus(long id, String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ReportEntity> findLockedById(long id);
}

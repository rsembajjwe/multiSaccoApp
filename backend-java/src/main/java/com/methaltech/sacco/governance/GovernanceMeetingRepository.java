package com.methaltech.sacco.governance;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface GovernanceMeetingRepository extends JpaRepository<GovernanceMeeting, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select meeting from GovernanceMeeting meeting where meeting.id = :id")
    Optional<GovernanceMeeting> lockById(@Param("id") String id);

    List<GovernanceMeeting> findAllByOrderByTenantIdAscScheduledAtDesc();
    List<GovernanceMeeting> findByTenantIdOrderByScheduledAtDesc(String tenantId);
}

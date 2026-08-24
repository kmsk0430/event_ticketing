package com.eventticketing.core.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface EventScheduleRepository extends JpaRepository<EventSchedule, Long> {

    List<EventSchedule> findAllByEventIdOrderByStartsAtAsc(Long eventId);

    List<EventSchedule> findAllByEventIdAndEndsAtAfterOrderByStartsAtAsc(Long eventId, LocalDateTime endsAt);

    List<EventSchedule> findAllByEventIdAndActiveTrueOrderByStartsAtAsc(Long eventId);

    List<EventSchedule> findAllByEventIdAndActiveTrueAndEndsAtAfterOrderByStartsAtAsc(Long eventId, LocalDateTime endsAt);

    boolean existsByEventId(Long eventId);

    boolean existsByIdAndActiveTrue(Long id);
}

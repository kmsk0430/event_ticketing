package com.eventticketing.core.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

    @Query("""
            select (count(s) > 0) from EventSchedule s, Event e
            where s.id = :id and s.eventId = e.id and s.active = true and e.active = true
            """)
    boolean existsBookableById(@Param("id") Long id);
}

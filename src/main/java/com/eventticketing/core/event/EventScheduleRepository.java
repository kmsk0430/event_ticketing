package com.eventticketing.core.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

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

    /**
     * 예매 가능 여부와 판매 마감을 한 번에 판정하기 위한 조회. 회차·이벤트가 모두 활성이면 시작 시각을, 아니면 빈 값을 돌려준다.
     * 호출자는 빈 값이면 EVENT_SCHEDULE_NOT_FOUND, 시작 시각이 지금 이하면 EVENT_SCHEDULE_CLOSED로 처리한다(환불 마감과 같은 기준).
     * 활성 여부와 마감을 한 쿼리로 합쳐 DB 왕복을 한 번으로 줄인다(3차 리뷰 P1).
     * Redis 선점 경로는 SETNX 뒤 승자의 트랜잭션에서만 호출한다(ReservationService#holdWithRedis).
     */
    @Query("""
            select s.startsAt from EventSchedule s, Event e
            where s.id = :id and s.eventId = e.id and s.active = true and e.active = true
            """)
    Optional<LocalDateTime> findBookableStartsAtById(@Param("id") Long id);

    interface EventNextStart {
        Long getEventId();
        LocalDateTime getNextStartsAt();
    }

    // 이벤트 목록의 "다음 회차" 표시용. 아직 시작하지 않은(판매 중인) 활성 회차 중 가장 이른 시작 시각을 이벤트별로 한 번에 가져온다.
    // 진행 중인 회차는 판매가 마감됐으므로 제외한다. 판매 중 회차가 없으면 결과에 없고 응답은 null이다.
    @Query("""
            select s.eventId as eventId, min(s.startsAt) as nextStartsAt from EventSchedule s
            where s.active = true and s.startsAt > :now and s.eventId in :eventIds
            group by s.eventId
            """)
    List<EventNextStart> findNextStartsAtByEventIds(@Param("eventIds") Collection<Long> eventIds, @Param("now") LocalDateTime now);
}

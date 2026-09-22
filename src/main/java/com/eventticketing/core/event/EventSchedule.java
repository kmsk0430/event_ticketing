package com.eventticketing.core.event;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventSchedule extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long eventId;

    private LocalDateTime startsAt;

    private LocalDateTime endsAt;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean active;

    @Builder
    private EventSchedule(Long eventId, LocalDateTime startsAt, LocalDateTime endsAt, boolean active) {
        this.eventId = eventId;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.active = active;
    }

    public static EventSchedule create(Long eventId, LocalDateTime startsAt, LocalDateTime endsAt) {
        if (!startsAt.isBefore(endsAt)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "Event schedule startsAt must be before endsAt.");
        }

        return EventSchedule.builder()
                .eventId(eventId)
                .startsAt(startsAt)
                .endsAt(endsAt)
                .active(true)
                .build();
    }

    public void update(LocalDateTime startsAt, LocalDateTime endsAt) {
        validatePeriod(startsAt, endsAt);
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    public void deactivate() {
        this.active = false;
    }

    /**
     * 사용자 환불은 공연 시작 전까지만 허용한다. 시작 시각과 같은 순간부터 차단한다.
     * 운영자 수동 환불과 예약 확정 실패 보상 취소는 이 규칙을 타지 않는다.
     */
    public void validateUserRefundable(LocalDateTime now) {
        if (!now.isBefore(startsAt)) {
            throw new BusinessException(ErrorCode.REFUND_NOT_ALLOWED_AFTER_START);
        }
    }

    private static void validatePeriod(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (!startsAt.isBefore(endsAt)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "Event schedule startsAt must be before endsAt.");
        }
    }
}

-- prod(ddl-auto=validate): 새 애플리케이션 배포 전에 적용한다.
-- 기존 reservation.schedule_seat_id는 단일 좌석 예약 호환용으로 유지한다.
-- 새 코드는 연결 행이 없는 기존 예약을 단일 좌석 예약으로 읽는다. 백필은 필요하지 않다.
-- 다중 좌석 예약 생성 후에는 구버전 앱으로 롤백하지 않는다(대표 좌석만 처리하는 구버전과 혼용 금지).
CREATE TABLE IF NOT EXISTS reservation_seat (
    reservation_id BIGINT NOT NULL,
    schedule_seat_id BIGINT NOT NULL,
    CONSTRAINT uk_reservation_seat UNIQUE (reservation_id, schedule_seat_id),
    INDEX idx_reservation_seat_seat (schedule_seat_id),
    CONSTRAINT fk_reservation_seat_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (id)
);

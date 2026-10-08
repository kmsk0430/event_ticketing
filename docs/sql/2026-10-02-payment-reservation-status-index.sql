-- prod(ddl-auto=validate): 새 애플리케이션 배포 전에 적용한다. Hibernate validate는 인덱스를 검사하지 않으므로 누락돼도 기동은 되지만
-- 결제 준비·예약 취소·만료 스케줄러의 예약별 결제 조회가 풀스캔을 탄다. local은 ddl-auto=update로 자동 생성된다.
CREATE INDEX idx_payment_reservation_status ON payment (reservation_id, status);

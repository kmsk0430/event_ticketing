package com.eventticketing.global.response;

import org.springframework.http.HttpStatus;

/**
 * 클라이언트가 분기할 수 있는 오류 코드. 응답의 {@code code} 필드에 enum 이름이, {@code message}에 사용자용 한글 문구가 실린다.
 *
 * <p>message는 화면에 그대로 보여 줄 수 있는 문장이어야 하며 "무엇이 안 됐는지"와 "다음에 무엇을 하면 되는지"를 담는다.
 * 세부 원인(영어 진단 문장)은 응답 detail에 실어 관리자 진단에 사용한다. 예상 밖 500 오류의 내부 정보는 노출하지 않는다.
 * 프론트는 화면 맥락에 맞게 code별로 문구를 덮어쓸 수 있다. 코드 이름은 프론트와의 계약이므로 바꾸지 않고 필요하면 추가한다.
 */
public enum ErrorCode {

    // 공통. 도메인 코드가 없는 예외는 이 코드로 분류하고 진단 문장은 detail에 싣는다.
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다. 다시 로그인한 뒤 시도해 주세요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "이 작업을 수행할 권한이 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 정보를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
    CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없는 요청입니다. 화면을 새로고침한 뒤 다시 확인해 주세요."),
    CONCURRENT_UPDATE(HttpStatus.CONFLICT, "다른 요청이 같은 데이터를 처리하고 있습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."),

    // 대상 없음 또는 사용자에게 공개되지 않는 대상은 404로 처리한다.
    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."),
    EVENT_SCHEDULE_NOT_FOUND(HttpStatus.NOT_FOUND, "예매할 수 없는 회차입니다."),
    SCHEDULE_SEAT_NOT_FOUND(HttpStatus.NOT_FOUND, "좌석 정보를 찾을 수 없습니다."),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "예약을 찾을 수 없습니다."),
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "결제 정보를 찾을 수 없습니다."),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원 정보를 찾을 수 없습니다."),

    // 예약·좌석 선점
    SCHEDULE_SEAT_MISMATCH(HttpStatus.BAD_REQUEST, "선택한 회차의 좌석이 아닙니다. 좌석을 다시 선택해 주세요."),
    EVENT_SCHEDULE_CLOSED(HttpStatus.CONFLICT, "판매가 마감된 회차입니다. 공연 시작 후에는 예매할 수 없습니다."),
    INVALID_SEAT_SELECTION(HttpStatus.BAD_REQUEST, "좌석은 1석 이상 10석까지 중복 없이 선택해 주세요."),
    SCHEDULE_SEAT_NOT_AVAILABLE(HttpStatus.CONFLICT, "이미 선점되었거나 예약된 좌석입니다. 좌석 상태를 다시 확인해 주세요."),
    RESERVATION_HOLD_EXPIRED(HttpStatus.CONFLICT, "좌석 선점 시간이 지났습니다. 좌석을 다시 선택해 주세요."),
    RESERVATION_NOT_PAYABLE(HttpStatus.CONFLICT, "결제할 수 없는 예약 상태입니다. 내 예약에서 상태를 확인해 주세요."),
    RESERVATION_NOT_CANCELABLE(HttpStatus.CONFLICT, "이미 만료되었거나 취소할 수 없는 예약입니다."),
    RESERVATION_NOT_REFUNDABLE(HttpStatus.CONFLICT, "환불할 수 없는 예약 상태입니다."),
    RESERVATION_STATE_INVALID(HttpStatus.CONFLICT, "현재 예약 상태에서는 처리할 수 없습니다. 내 예약에서 상태를 확인해 주세요."),

    // 결제
    PAYMENT_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 진행 중인 결제가 있습니다. 내 결제에서 상태를 확인해 주세요."),
    PAYMENT_READY_MISMATCH(HttpStatus.CONFLICT, "기존 결제 정보가 현재 예약과 다릅니다. 내 결제에서 상태를 확인해 주세요."),
    PAYMENT_AMOUNT_MISMATCH(HttpStatus.BAD_REQUEST, "결제 금액이 주문 금액과 달라 승인하지 않았습니다."),
    PAYMENT_KEY_MISMATCH(HttpStatus.BAD_REQUEST, "결제 정보가 일치하지 않습니다. 내 결제에서 상태를 확인해 주세요."),
    PAYMENT_NOT_CONFIRMABLE(HttpStatus.CONFLICT, "승인할 수 없는 결제 상태입니다. 결과 확인 전 다시 결제하지 말고 내 결제에서 상태를 확인해 주세요."),
    PAYMENT_CONFIRM_MISMATCH(HttpStatus.CONFLICT, "결제사 승인 결과가 주문 정보와 다릅니다. 결제는 확정되지 않았고 자동으로 점검됩니다. 다시 결제하지 말고 내 결제에서 상태를 확인해 주세요."),
    PAYMENT_LOOKUP_MISMATCH(HttpStatus.CONFLICT, "결제사 조회 결과가 주문 정보와 다릅니다. 결제 상태가 자동으로 점검됩니다. 내 결제에서 상태를 확인해 주세요."),
    PAYMENT_GATEWAY_NOT_APPROVED(HttpStatus.CONFLICT, "결제사에서 승인되지 않은 결제입니다. 결제는 확정되지 않았습니다."),
    PAYMENT_STATE_INVALID(HttpStatus.CONFLICT, "현재 결제 상태에서는 처리할 수 없습니다. 내 결제에서 상태를 확인해 주세요."),
    REFUNDABLE_PAYMENT_NOT_FOUND(HttpStatus.CONFLICT, "환불할 결제를 찾을 수 없습니다. 내 결제 목록을 새로고침해 주세요."),
    REFUND_NOT_ALLOWED_AFTER_START(HttpStatus.CONFLICT, "공연이 시작된 회차는 환불할 수 없습니다."),
    REFUND_REQUIRES_MANUAL_REVIEW(HttpStatus.CONFLICT, "환불 처리에 확인이 필요합니다. 고객센터로 문의해 주세요."),
    PAYMENT_NOT_USER_REFUND(HttpStatus.CONFLICT, "사용자 환불 대상이 아닌 결제입니다."),
    PAYMENT_CANCEL_MISMATCH(HttpStatus.CONFLICT, "결제사 취소 결과가 일치하지 않습니다. 환불 상태가 자동으로 점검됩니다."),

    // 회원·인증
    LOGIN_ID_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다."),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."),
    INVALID_ACCESS_TOKEN(HttpStatus.UNAUTHORIZED, "인증이 만료되었거나 유효하지 않습니다. 다시 로그인해 주세요."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "로그인 정보가 만료되었습니다. 다시 로그인해 주세요."),

    // 관리자. 응답 detail에 영어 진단 문장을 함께 실어 운영자가 원인을 바로 볼 수 있게 한다.
    VENUE_NOT_FOUND(HttpStatus.NOT_FOUND, "공연장을 찾을 수 없습니다."),
    VENUE_SEAT_NOT_FOUND(HttpStatus.NOT_FOUND, "공연장 좌석을 찾을 수 없습니다."),
    VENUE_SEAT_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 존재하는 공연장 좌석입니다."),
    VENUE_INACTIVE(HttpStatus.CONFLICT, "비활성 공연장은 사용할 수 없습니다."),
    VENUE_HAS_ACTIVE_EVENTS(HttpStatus.CONFLICT, "활성 이벤트가 있는 공연장은 비활성화할 수 없습니다."),
    EVENT_INACTIVE(HttpStatus.CONFLICT, "비활성 이벤트에는 회차를 추가할 수 없습니다."),
    EVENT_HAS_RESERVATIONS(HttpStatus.CONFLICT, "예약 이력이 있는 이벤트·회차는 변경할 수 없습니다."),
    EVENT_VENUE_LOCKED(HttpStatus.CONFLICT, "회차가 만들어진 뒤에는 공연장을 바꿀 수 없습니다."),
    SCHEDULE_SEAT_SECTION_NOT_FOUND(HttpStatus.NOT_FOUND, "좌석 구역을 찾을 수 없습니다."),
    SCHEDULE_SEAT_ALREADY_EXISTS(HttpStatus.CONFLICT, "회차에 이미 존재하는 좌석입니다."),
    SCHEDULE_SEAT_PRICE_LOCKED(HttpStatus.CONFLICT, "선택 가능 상태의 좌석만 가격을 바꿀 수 있습니다."),
    ADMIN_MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "관리자 계정을 찾을 수 없습니다."),
    ADMIN_PERMISSION_NOT_ALLOWED(HttpStatus.CONFLICT, "변경할 수 없는 권한입니다.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}

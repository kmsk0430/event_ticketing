# 관리자 역할과 세부 권한

## 역할

- `USER`: 일반 회원. 공개 회원가입은 항상 이 역할로 생성된다.
- `ADMIN`: 부여받은 `AdminPermission`만 사용할 수 있다.
- `SUPER_ADMIN`: 모든 `AdminPermission`을 자동으로 가진다.

`SUPER_ADMIN`은 애플리케이션 API로 생성하거나 권한을 변경하지 않는다. 최초 구축 시 운영자가 DB에
직접 한 계정만 등록하고, 그 계정으로 필요한 `ADMIN` 계정을 생성한다.

## 세부 권한

| 권한 | 범위 |
|---|---|
| `ADMIN_ACCOUNT_VIEW` | 관리자 계정과 감사 로그 조회 |
| `ADMIN_ACCOUNT_CREATE` | 관리자 계정 생성 |
| `ADMIN_ACCOUNT_UPDATE` | 다른 관리자의 권한 변경 |
| `VENUE_MANAGE` | 공연장 생성 |
| `SEAT_MANAGE` | 공연장 좌석·회차 좌석 생성 |
| `EVENT_MANAGE` | 이벤트 생성 |
| `SCHEDULE_MANAGE` | 이벤트 회차 생성 |
| `PAYMENT_RECOVERY_VIEW` | 결제 복구 대상·실패 이력 조회 |
| `PAYMENT_RECOVERY_EXECUTE` | 결제 복구 수동 실행 |
| `REFUND_MANAGE` | 향후 관리자 수동 환불 기능 |

일반 관리자는 자신이 가진 권한의 부분집합만 새 관리자에게 부여할 수 있다. 자기 자신의 권한은 변경할
수 없다. 권한 변경 시 `tokenVersion`이 증가하므로 변경 전에 발급된 access token은 즉시 인증에서
제외된다.

## 최고 관리자 최초 등록

1. 운영 환경 밖의 안전한 도구로 비밀번호의 BCrypt 해시를 만든다.
2. 아래 SQL의 값들을 실제 운영 값으로 바꿔 DB 콘솔에서 직접 실행한다.
3. 평문 비밀번호와 완성된 SQL을 Git, 셸 히스토리, 애플리케이션 로그에 남기지 않는다.
4. 로그인 후 필요한 관리자 계정을 API로 생성한다.

```sql
INSERT INTO member (
    login_id,
    password,
    name,
    phone_number,
    status,
    role,
    token_version,
    created_at,
    updated_at
) VALUES (
    '<SUPER_ADMIN_LOGIN_ID>',
    '<BCRYPT_PASSWORD_HASH>',
    '<SUPER_ADMIN_NAME>',
    '<SUPER_ADMIN_PHONE_NUMBER>',
    'ACTIVE',
    'SUPER_ADMIN',
    0,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
);
```

`SUPER_ADMIN`은 `member_permission` 행이 없어도 코드에서 모든 권한을 가진 것으로 해석한다.

## 관리자 계정 API

```text
POST  /admin/members                         관리자 생성
GET   /admin/members                         관리자 목록
PATCH /admin/members/{memberId}/permissions 권한 변경
GET   /admin/members/audit-logs              감사 로그 조회
```

관리자 생성과 권한 변경, 결제 복구 수동 실행은 `admin_audit_log`에 처리자와 대상, 작업 종류, 세부
내용, 시각을 기록한다.

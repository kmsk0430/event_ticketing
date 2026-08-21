#!/usr/bin/env python3
"""로컬 수동 테스트용 시드 데이터 생성기.

서울월드컵경기장을 축소한 구조(4스탠드 x 2층 x 4구역 = 32구역, 8열 x 20석 = 5,120석)로
공연장과 좌석을 만들고, 이벤트와 회차를 생성한다.

회원/공연장/좌석/이벤트/회차는 모두 실제 API를 통해 만든다.
비밀번호 해싱과 검증 로직을 그대로 태워야 로그인이 되고, 앱이 만드는 것과 같은 모양의
데이터가 남기 때문이다.

등급별 가격 차등만 API로 표현할 수 없어(회차 생성의 defaultPrice 가 전 좌석 공통) 마지막에
SQL 로 조정한다. 실행 후 안내되는 SQL 을 그대로 실행하면 된다.

전제:
- 앱이 http://localhost:8080/api 로 떠 있어야 한다 (./gradlew bootRun)
- 이미 이벤트가 있으면 중복 생성을 막기 위해 중단한다

사용법 (공연장/이벤트 생성은 관리자 API라 관리자 계정이 필요하다):
    SEED_ADMIN_LOGIN_ID=<관리자 id> SEED_ADMIN_PASSWORD=<비밀번호> python3 scripts/seed-local.py
    API_BASE=http://localhost:8080/api SEED_ADMIN_LOGIN_ID=... SEED_ADMIN_PASSWORD=... python3 scripts/seed-local.py
"""
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta

API = os.environ.get("API_BASE", "http://localhost:8080/api")

ROWS = list("ABCDEFGH")  # 8열
SEATS_PER_ROW = 20       # 열당 20석
GAP_X = 15               # 좌석 간 x 간격
ROW_GAP_Y = 20           # 열 간 y 간격

PRICE_DEFAULT = 90000    # 회차 생성 시 전 좌석에 적용되는 기본가 (1층 일반석 기준)
PRICE_VIP = 150000
PRICE_UPPER = 60000
PRICE_WHEELCHAIR = 45000


def call(method, path, body=None, token=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as response:
            return json.loads(response.read().decode() or "{}")
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"{method} {path} -> {e.code} {e.read().decode()[:300]}")
    except urllib.error.URLError as e:
        raise RuntimeError(f"{method} {path} -> 앱에 연결할 수 없다 ({e.reason}). bootRun 중인지 확인한다.")


def data_of(response):
    return response.get("data", response)


def sections():
    """(구역명, 층, 스탠드, x 시작점, 열별 y 좌표) 목록.

    캔버스는 대략 x 60~2340, y 140~1460. 그라운드는 x 700~1700, y 500~1100 으로 가정하고
    그 바깥을 스탠드가 둘러싸도록 배치한다. 1층이 그라운드에 가깝고 2층이 바깥이다.
    """
    out = []
    ns_x = [700, 1000, 1300, 1600]        # 북/남 스탠드 구역 4개의 x 시작점
    side_y = [500, 680, 860, 1040]        # 서/동 스탠드 구역 4개의 y 밴드

    for i in range(4):
        # 북측: 열이 위로 올라간다 (A열이 그라운드에 가장 가깝다)
        out.append((f"N{i + 1}", 1, "N", ns_x[i], [460 - r * ROW_GAP_Y for r in range(8)]))
        out.append((f"N{i + 5}", 2, "N", ns_x[i], [280 - r * ROW_GAP_Y for r in range(8)]))
        # 남측: 열이 아래로 내려간다
        out.append((f"S{i + 1}", 1, "S", ns_x[i], [1140 + r * ROW_GAP_Y for r in range(8)]))
        out.append((f"S{i + 5}", 2, "S", ns_x[i], [1320 + r * ROW_GAP_Y for r in range(8)]))
        # 서측(본부석)
        out.append((f"W{i + 1}", 1, "W", 380, [side_y[i] + r * ROW_GAP_Y for r in range(8)]))
        out.append((f"W{i + 5}", 2, "W", 60, [side_y[i] + r * ROW_GAP_Y for r in range(8)]))
        # 동측
        out.append((f"E{i + 1}", 1, "E", 1735, [side_y[i] + r * ROW_GAP_Y for r in range(8)]))
        out.append((f"E{i + 5}", 2, "E", 2055, [side_y[i] + r * ROW_GAP_Y for r in range(8)]))
    return out


def seat_type(stand, tier):
    # 본부석(서측) 1층은 VIP
    return "VIP" if (stand == "W" and tier == 1) else "NORMAL"


def abort_if_seeded():
    events = data_of(call("GET", "/events?page=0&size=1"))
    if events.get("totalElements", 0) > 0:
        sys.exit(
            "이미 이벤트가 있어 중단한다. 중복 시드를 막기 위한 가드다.\n"
            "다시 넣으려면 DB를 비우고 실행한다:\n"
            "  docker compose -f docker-compose.db.yml down -v\n"
            "  docker compose -f docker-compose.db.yml up -d\n"
            "  (앱 재기동 후) python3 scripts/seed-local.py"
        )


def main():
    abort_if_seeded()

    # 1) 회원 -----------------------------------------------------------------
    members = [
        ("test1", "김민섭", "01011111111"),
        ("test2", "이서준", "01022222222"),
        ("test3", "박지우", "01033333333"),
        ("test4", "최유나", "01044444444"),
        ("test5", "정하람", "01055555555"),
    ]
    created = 0
    for login_id, name, phone in members:
        try:
            call("POST", "/members", {
                "loginId": login_id,
                "password": "1111",
                "name": name,
                "phoneNumber": phone,
            })
            created += 1
        except RuntimeError as e:
            print(f"  회원 {login_id} 건너뜀: {e}")
    print(f"[1/5] 회원 {created}명 생성 (비밀번호는 모두 1111)")

    # 공연장/이벤트 생성은 관리자 API(/admin/**)라 관리자 계정이 필요하다.
    # 최초 SUPER_ADMIN 등록 절차는 docs/admin-authorization.md 참조.
    admin_id = os.environ.get("SEED_ADMIN_LOGIN_ID")
    admin_pw = os.environ.get("SEED_ADMIN_PASSWORD")
    if not admin_id or not admin_pw:
        sys.exit(
            "관리자 계정 정보가 필요하다. docs/admin-authorization.md 절차로 SUPER_ADMIN을 등록한 뒤:\n"
            "  SEED_ADMIN_LOGIN_ID=<id> SEED_ADMIN_PASSWORD=<pw> python3 scripts/seed-local.py"
        )
    token = data_of(call("POST", "/auth/login", {"loginId": admin_id, "password": admin_pw}))["accessToken"]
    print("[2/5] 관리자 로그인 완료")

    # 2) 공연장 ---------------------------------------------------------------
    venue_id = data_of(call("POST", "/admin/venues", {
        "name": "서울월드컵경기장",
        "address": "서울특별시 마포구 월드컵로 240",
    }, token))["id"]
    print(f"[3/5] 공연장 생성 venueId={venue_id}")

    # 3) 좌석 -----------------------------------------------------------------
    total = 0
    for section, tier, stand, base_x, row_ys in sections():
        base_type = seat_type(stand, tier)
        for idx, row in enumerate(ROWS):
            y = row_ys[idx]
            if tier == 1 and row == "A":
                # 1층 각 구역 A열 끝 2석은 휠체어석으로 둔다
                call("POST", f"/admin/venues/{venue_id}/seats/bulk", {
                    "section": section, "rowName": row,
                    "startNumber": 1, "endNumber": SEATS_PER_ROW - 2,
                    "startX": base_x, "startY": y, "gapX": GAP_X,
                    "seatType": base_type,
                }, token)
                call("POST", f"/admin/venues/{venue_id}/seats/bulk", {
                    "section": section, "rowName": row,
                    "startNumber": SEATS_PER_ROW - 1, "endNumber": SEATS_PER_ROW,
                    "startX": base_x + (SEATS_PER_ROW - 2) * GAP_X,
                    "startY": y, "gapX": GAP_X,
                    "seatType": "WHEELCHAIR",
                }, token)
            else:
                call("POST", f"/admin/venues/{venue_id}/seats/bulk", {
                    "section": section, "rowName": row,
                    "startNumber": 1, "endNumber": SEATS_PER_ROW,
                    "startX": base_x, "startY": y, "gapX": GAP_X,
                    "seatType": base_type,
                }, token)
            total += SEATS_PER_ROW
    print(f"[4/5] 좌석 {total}석 생성")

    # 4) 이벤트와 회차 ---------------------------------------------------------
    base = (datetime.now() + timedelta(days=7)).replace(hour=19, minute=0, second=0, microsecond=0)
    plan = [
        ("2026 K리그1 FC서울 vs 전북현대", [
            ("1차전", base, 120),
            ("2차전", base + timedelta(days=7), 120),
            ("3차전", base + timedelta(days=14), 120),
        ]),
        ("2026 서울 뮤직 페스티벌", [
            ("DAY 1", base + timedelta(days=21), 240),
            ("DAY 2", base + timedelta(days=22), 240),
        ]),
    ]

    schedules = []
    for title, entries in plan:
        event_id = data_of(call("POST", "/admin/events", {"venueId": venue_id, "title": title}, token))["id"]
        for label, starts_at, minutes in entries:
            schedule_id = data_of(call("POST", "/admin/event-schedules", {
                "eventId": event_id,
                "startsAt": starts_at.strftime("%Y-%m-%dT%H:%M:%S"),
                "endsAt": (starts_at + timedelta(minutes=minutes)).strftime("%Y-%m-%dT%H:%M:%S"),
                "defaultPrice": PRICE_DEFAULT,
            }, token))["id"]
            schedules.append((title, label, schedule_id, starts_at))
            print(f"      scheduleId={schedule_id}  {title} / {label} / {starts_at:%Y-%m-%d %H:%M}")
    print(f"[5/5] 이벤트 {len(plan)}개, 회차 {len(schedules)}개 생성 "
          f"(회차별 좌석 {total}석이 {PRICE_DEFAULT:,}원으로 자동 생성됨)")

    print(f"""
남은 작업: 등급별 가격 차등
회차 생성 API 의 defaultPrice 는 전 좌석에 동일하게 적용되므로 아래 SQL 로 조정한다.

  docker exec -i event-ticketing-mariadb \\
    mariadb -uevent_ticketing -p1234 event_ticketing <<'SQL'
  UPDATE schedule_seat SET price = {PRICE_VIP} WHERE seat_type = 'VIP';
  UPDATE schedule_seat SET price = {PRICE_WHEELCHAIR} WHERE seat_type = 'WHEELCHAIR';
  UPDATE schedule_seat SET price = {PRICE_UPPER}
    WHERE seat_type = 'NORMAL' AND CAST(SUBSTRING(section, 2) AS UNSIGNED) >= 5;
  SQL
""")


if __name__ == "__main__":
    main()

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080/api';
const MEMBER_COUNT = Number(__ENV.MEMBER_COUNT || 100);
const RUN_ID = __ENV.RUN_ID || `${Date.now()}`;
const SCENARIO = __ENV.SCENARIO || 'sustained';
const VUS = Number(__ENV.VUS || 100);
const START_DELAY_SECONDS = Number(__ENV.START_DELAY_SECONDS || 5);
const WARM_UP_SPREAD_SECONDS = Number(__ENV.WARM_UP_SPREAD_SECONDS || START_DELAY_SECONDS);
const HOLD_IMPL = __ENV.HOLD_IMPL || 'db';
// 1이면 전원이 같은 좌석을 두고 경합(충돌 경로 비교), N이면 좌석 N개에 분산(성공 경로 처리량 비교).
const SEAT_COUNT = Number(__ENV.SEAT_COUNT || 1);
const SETUP_TIMEOUT = __ENV.SETUP_TIMEOUT || '60s';

const scenarios = {
  sustained: {
    executor: 'constant-vus',
    vus: VUS,
    duration: __ENV.DURATION || '30s',
  },
  once: {
    executor: 'per-vu-iterations',
    vus: VUS,
    iterations: 1,
    maxDuration: __ENV.DURATION || '30s',
  },
  once_warm: {
    executor: 'per-vu-iterations',
    vus: VUS,
    iterations: 1,
    maxDuration: __ENV.DURATION || '30s',
  },
};

if (!scenarios[SCENARIO]) {
  throw new Error(`Unknown SCENARIO: ${SCENARIO}. Use "sustained", "once", or "once_warm".`);
}

if (HOLD_IMPL !== 'db' && HOLD_IMPL !== 'redis' && HOLD_IMPL !== 'pessimistic') {
  throw new Error(`Unknown HOLD_IMPL: ${HOLD_IMPL}. Use "db", "redis", or "pessimistic".`);
}

export const options = {
  scenarios: {
    hold_contention: scenarios[SCENARIO],
  },
  setupTimeout: SETUP_TIMEOUT,
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    'http_req_duration{name:hold_same_seat}': ['p(95)<1000'],
    hold_unexpected: ['rate<0.01'],
  },
};

const holdSuccess = new Counter('hold_success');
const holdConflict = new Counter('hold_conflict');
const holdUnexpected = new Rate('hold_unexpected');
const warmUpUnexpected = new Rate('warm_up_unexpected');

export function setup() {
  // 공연장/이벤트/좌석 생성은 관리자 API(/admin/**)라 관리자 계정이 필요하다.
  // 최초 SUPER_ADMIN 등록 절차는 docs/admin-authorization.md 참조.
  const adminToken = adminLogin();
  const venueId = createVenue(adminToken);
  createVenueSeats(adminToken, venueId);
  const eventId = createEvent(adminToken, venueId);
  const scheduleId = createEventSchedule(adminToken, eventId);
  const scheduleSeatIds = getScheduleSeatIds(adminToken, scheduleId);
  const members = createMembers();

  return {
    scheduleId,
    scheduleSeatIds,
    members,
    fireAt: Date.now() + (START_DELAY_SECONDS * 1000),
  };
}

export default function (data) {
  waitUntilWarmUpSlot(data.fireAt);
  warmUpConnection();
  waitUntilFireAt(data.fireAt);

  const member = data.members[(__VU - 1) % data.members.length];
  const scheduleSeatId = data.scheduleSeatIds[(__VU - 1) % data.scheduleSeatIds.length];
  const payload = JSON.stringify({
    scheduleId: data.scheduleId,
    scheduleSeatId,
  });

  const response = http.post(`${BASE_URL}/${holdPath()}`, payload, {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${member.accessToken}`,
    },
    tags: { name: 'hold_same_seat' },
  });

  const success = response.status === 200;
  const body = parseJson(response.body);
  const expectedConflict = response.status === 409 && body?.code === 'SCHEDULE_SEAT_NOT_AVAILABLE';

  if (success) {
    holdSuccess.add(1);
  } else if (expectedConflict) {
    holdConflict.add(1);
  }

  holdUnexpected.add(!(success || expectedConflict));

  check(response, {
    'hold returned expected result': () => success || expectedConflict,
  });

  sleep(1);
}

function holdPath() {
  if (HOLD_IMPL === 'redis') {
    return 'reservations/hold';
  }

  if (HOLD_IMPL === 'pessimistic') {
    return 'reservations/pessimistic/hold';
  }

  return 'reservations/conditional/hold';
}

function waitUntilFireAt(fireAt) {
  if (SCENARIO !== 'once' && SCENARIO !== 'once_warm') {
    return;
  }

  const remainingMillis = fireAt - Date.now();
  if (remainingMillis > 0) {
    sleep(remainingMillis / 1000);
  }
}

function warmUpConnection() {
  if (SCENARIO !== 'once_warm') {
    return;
  }

  const response = http.get(`${BASE_URL}/ping`, {
    tags: { name: 'warm_up_connection' },
  });

  warmUpUnexpected.add(response.status !== 200);

  check(response, {
    'warm-up ping succeeded': (res) => res.status === 200,
  });
}

function waitUntilWarmUpSlot(fireAt) {
  if (SCENARIO !== 'once_warm') {
    return;
  }

  const spreadMillis = Math.max(0, WARM_UP_SPREAD_SECONDS * 1000);
  if (spreadMillis === 0) {
    return;
  }

  const vuIndex = Math.max(0, __VU - 1);
  const vuCount = Math.max(1, VUS);
  const offsetMillis = vuCount === 1
    ? 0
    : Math.floor((spreadMillis * vuIndex) / (vuCount - 1));
  const warmUpAt = fireAt - spreadMillis + offsetMillis;
  const remainingMillis = warmUpAt - Date.now();

  if (remainingMillis > 0) {
    sleep(remainingMillis / 1000);
  }
}

function createVenue(accessToken) {
  const response = http.post(
    `${BASE_URL}/admin/venues`,
    JSON.stringify({ name: `K6-VENUE-${RUN_ID}`, address: 'k6' }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
    },
  );

  check(response, {
    'setup venue created': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.id) {
    throw new Error(`Failed to create setup venue: ${response.status} ${response.body}`);
  }

  return body.data.id;
}

function createVenueSeats(accessToken, venueId) {
  const response = http.post(
    `${BASE_URL}/admin/venues/${venueId}/seats/bulk`,
    JSON.stringify({
      section: 'A',
      rowName: '1',
      startNumber: 1,
      endNumber: Math.max(1, SEAT_COUNT),
      startX: 100,
      startY: 80,
      gapX: 15,
      seatType: 'NORMAL',
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
    },
  );

  check(response, {
    'setup venue seats created': (res) => res.status === 200,
  });
}

function createEvent(accessToken, venueId) {
  const response = http.post(
    `${BASE_URL}/admin/events`,
    JSON.stringify({ venueId, title: `K6-EVENT-${RUN_ID}` }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
    },
  );

  check(response, {
    'setup event created': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.id) {
    throw new Error(`Failed to create setup event: ${response.status} ${response.body}`);
  }

  return body.data.id;
}

function createEventSchedule(accessToken, eventId) {
  // toISOString()은 UTC 문자열인데 서버는 이를 자기 시간대(KST)의 시각으로 읽는다. 1시간 뒤로 잡으면
  // KST에서는 이미 지난 시각이 되어 판매 마감(EVENT_SCHEDULE_CLOSED)으로 좌석 조회·선점이 막힌다.
  // 시간대 차이(최대 ±14시간)와 무관하게 미래가 되도록 이틀 뒤로 잡는다.
  const startsAt = new Date(Date.now() + 48 * 60 * 60 * 1000);
  const endsAt = new Date(startsAt.getTime() + 2 * 60 * 60 * 1000);
  const response = http.post(
    `${BASE_URL}/admin/event-schedules`,
    JSON.stringify({
      eventId,
      startsAt: startsAt.toISOString().slice(0, 19),
      endsAt: endsAt.toISOString().slice(0, 19),
      defaultPrice: 10000,
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
    },
  );

  check(response, {
    'setup event schedule created': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.id) {
    throw new Error(`Failed to create setup event schedule: ${response.status} ${response.body}`);
  }

  return body.data.id;
}

function getScheduleSeatIds(accessToken, scheduleId) {
  const response = http.get(
    `${BASE_URL}/event-schedules/${scheduleId}/seats`,
    {
      headers: {
        Authorization: `Bearer ${accessToken}`,
      },
    },
  );

  check(response, {
    'setup schedule seats found': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || body.data.length < SEAT_COUNT) {
    throw new Error(`Failed to find ${SEAT_COUNT} setup schedule seats: ${response.status}`);
  }

  return body.data.slice(0, SEAT_COUNT).map((seat) => seat.id);
}

function createMembers() {
  const members = [];

  for (let i = 1; i <= MEMBER_COUNT; i += 1) {
    members.push(createMember(i));
  }

  return members;
}

function createMember(index) {
  const loginId = `k6-${RUN_ID}-${index}`;
  const password = '1234';
  const response = http.post(
    `${BASE_URL}/members`,
    JSON.stringify({
      loginId,
      password,
      name: `k6-user-${index}`,
      phoneNumber: `010${String(index).replace(/\D/g, '').padStart(8, '0').slice(-8)}`,
    }),
    { headers: { 'Content-Type': 'application/json' } },
  );

  check(response, {
    'setup member created': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.id) {
    throw new Error(`Failed to create setup member: ${response.status} ${response.body}`);
  }

  return {
    id: body.data.id,
    accessToken: login(loginId, password),
  };
}

function adminLogin() {
  const loginId = __ENV.ADMIN_LOGIN_ID;
  const password = __ENV.ADMIN_PASSWORD;
  if (!loginId || !password) {
    throw new Error('setup에는 관리자 계정이 필요하다. ADMIN_LOGIN_ID/ADMIN_PASSWORD 환경변수를 넘긴다.');
  }
  return login(loginId, password);
}

function login(loginId, password) {
  const response = http.post(
    `${BASE_URL}/auth/login`,
    JSON.stringify({ loginId, password }),
    { headers: { 'Content-Type': 'application/json' } },
  );

  check(response, {
    'setup member logged in': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.accessToken) {
    throw new Error(`Failed to login setup member: ${response.status} ${response.body}`);
  }

  return body.data.accessToken;
}

function parseJson(value) {
  try {
    return JSON.parse(value);
  } catch (error) {
    return null;
  }
}

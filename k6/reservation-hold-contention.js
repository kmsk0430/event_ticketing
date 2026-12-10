import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

// 서버를 여러 대 띄웠으면 BASE_URLS에 쉼표로 나열한다. VU는 번호 순서대로 한 대씩 나눠 맡는다.
const BASE_URLS = (__ENV.BASE_URLS || __ENV.BASE_URL || 'http://localhost:8080/api')
  .split(',')
  .map((url) => url.trim())
  .filter(Boolean);
// 준비 단계(관리자·회원 로그인, 공연 데이터 생성)는 첫 번째 서버로만 보낸다.
const BASE_URL = BASE_URLS[0];
const MEMBER_COUNT = Number(__ENV.MEMBER_COUNT || 100);
// 회원 로그인 ID 접두사. 회원은 실행마다 만들지 않고 `${MEMBER_PREFIX}-번호`를 재사용한다.
const MEMBER_PREFIX = __ENV.MEMBER_PREFIX || 'k6-member';
const RUN_ID = __ENV.RUN_ID || `${Date.now()}`;
const SCENARIO = __ENV.SCENARIO || 'sustained';
const VUS = Number(__ENV.VUS || 100);
const START_DELAY_SECONDS = Number(__ENV.START_DELAY_SECONDS || 5);
const WARM_UP_SPREAD_SECONDS = Number(__ENV.WARM_UP_SPREAD_SECONDS || START_DELAY_SECONDS);
const HOLD_IMPL = __ENV.HOLD_IMPL || 'db';
// 1이면 전원이 같은 좌석을 두고 경합(충돌 경로 비교), N이면 좌석 N개에 분산(성공 경로 처리량 비교).
const SEAT_COUNT = Number(__ENV.SEAT_COUNT || 1);
const SETUP_TIMEOUT = __ENV.SETUP_TIMEOUT || '60s';
// setup()에서 회원 로그인(없으면 가입)을 몇 명씩 동시에 보낼지 정한다.
const SETUP_CONCURRENCY = Math.max(1, Number(__ENV.SETUP_CONCURRENCY || 20));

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
  // http.batch의 동시 요청 수. 요청이 모두 같은 호스트로 가므로 호스트별 상한도 함께 올린다(기본 6).
  batch: SETUP_CONCURRENCY,
  batchPerHost: SETUP_CONCURRENCY,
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
  const members = loadMembers();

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

  const response = http.post(`${vuBaseUrl()}/${holdPath()}`, payload, {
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

function vuBaseUrl() {
  return BASE_URLS[Math.max(0, __VU - 1) % BASE_URLS.length];
}

function warmUpConnection() {
  if (SCENARIO !== 'once_warm') {
    return;
  }

  const response = http.get(`${vuBaseUrl()}/ping`, {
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

// 회원은 실행마다 새로 만들지 않고 고정된 로그인 ID를 재사용한다. 먼저 로그인해 보고, 없는 회원(401)만 가입시킨
// 뒤 다시 로그인한다. 가입은 그 회원 번호를 처음 쓰는 실행에서만 일어난다. 액세스 토큰은 만료되고 서버가 세션을
// 확인하므로 로그인은 실행마다 한다.
// 로그인·가입은 요청마다 서버가 비밀번호 해시(BCrypt)를 계산해 한 명씩 보내면 회원 수에 비례해 오래 걸린다.
// SETUP_CONCURRENCY명씩 묶어 동시에 보낸다. 반환 순서는 회원 번호 순서다.
function loadMembers() {
  const members = [];

  for (let first = 1; first <= MEMBER_COUNT; first += SETUP_CONCURRENCY) {
    const indexes = [];
    for (let index = first; index < first + SETUP_CONCURRENCY && index <= MEMBER_COUNT; index += 1) {
      indexes.push(index);
    }

    const responses = loginMembers(indexes);
    const missing = indexes.filter((index, position) => responses[position].status === 401);
    if (missing.length > 0) {
      signUpMembers(missing);
      const retried = loginMembers(missing);
      missing.forEach((index, position) => {
        responses[indexes.indexOf(index)] = retried[position];
      });
    }

    responses.forEach((response, position) => {
      members.push({ loginId: memberLoginId(indexes[position]), accessToken: readAccessToken(response) });
    });
  }

  return members;
}

const MEMBER_PASSWORD = '1234';
const JSON_PARAMS = { headers: { 'Content-Type': 'application/json' } };

function memberLoginId(index) {
  return `${MEMBER_PREFIX}-${index}`;
}

function loginMembers(indexes) {
  return http.batch(indexes.map((index) => ({
    method: 'POST',
    url: `${BASE_URL}/auth/login`,
    body: JSON.stringify({ loginId: memberLoginId(index), password: MEMBER_PASSWORD }),
    params: JSON_PARAMS,
  })));
}

function signUpMembers(indexes) {
  const responses = http.batch(indexes.map((index) => ({
    method: 'POST',
    url: `${BASE_URL}/members`,
    body: JSON.stringify({
      loginId: memberLoginId(index),
      password: MEMBER_PASSWORD,
      name: `k6-user-${index}`,
      phoneNumber: `010${String(index).replace(/\D/g, '').padStart(8, '0').slice(-8)}`,
    }),
    params: JSON_PARAMS,
  })));

  responses.forEach((response, position) => {
    check(response, {
      'setup member created': (res) => res.status === 200,
    });
    // 로그인은 401인데 가입이 409면 같은 ID의 회원이 탈퇴 상태이거나 비밀번호가 다르다.
    if (response.status !== 200) {
      throw new Error(
        `Failed to create setup member ${memberLoginId(indexes[position])}: ${response.status} ${response.body}`,
      );
    }
  });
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

  return readAccessToken(response);
}

function readAccessToken(response) {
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

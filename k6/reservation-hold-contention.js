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
  const seatId = createSeat();
  const memberIds = createMembers();

  return {
    seatId,
    memberIds,
    fireAt: Date.now() + (START_DELAY_SECONDS * 1000),
  };
}

export default function (data) {
  waitUntilWarmUpSlot(data.fireAt);
  warmUpConnection();
  waitUntilFireAt(data.fireAt);

  const memberId = data.memberIds[(__VU - 1) % data.memberIds.length];
  const payload = JSON.stringify({
    memberId,
    seatId: data.seatId,
  });

  const response = http.post(`${BASE_URL}/${holdPath()}`, payload, {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'hold_same_seat' },
  });

  const success = response.status === 200;
  const expectedConflict = response.status === 409 && response.body.includes('Seat is not available.');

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
    return 'reservations/redis/hold';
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

function createSeat() {
  const response = http.post(
    `${BASE_URL}/seats`,
    JSON.stringify({ seatNumber: `K6-HOLD-${RUN_ID}` }),
    { headers: { 'Content-Type': 'application/json' } },
  );

  check(response, {
    'setup seat created': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.id) {
    throw new Error(`Failed to create setup seat: ${response.status} ${response.body}`);
  }

  return body.data.id;
}

function createMembers() {
  const memberIds = [];

  for (let i = 1; i <= MEMBER_COUNT; i += 1) {
    const response = http.post(
      `${BASE_URL}/members`,
      JSON.stringify({
        loginId: `k6-${RUN_ID}-${i}`,
        password: '1234',
        name: `k6-user-${i}`,
        phoneNumber: `010${String(i).padStart(8, '0')}`,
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

    memberIds.push(body.data.id);
  }

  return memberIds;
}

function parseJson(value) {
  try {
    return JSON.parse(value);
  } catch (error) {
    return null;
  }
}

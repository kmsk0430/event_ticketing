import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080/api';
const RUN_ID = __ENV.RUN_ID || `${Date.now()}`;

export const options = {
  scenarios: {
    seat_create_load: {
      executor: 'ramping-vus',
      stages: [
        { duration: '10s', target: Number(__ENV.VUS || 20) },
        { duration: __ENV.DURATION || '30s', target: Number(__ENV.VUS || 20) },
        { duration: '10s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
  },
};

export function setup() {
  // 좌석/이벤트 생성은 관리자 API(/admin/**)라 관리자 계정이 필요하다.
  // 최초 SUPER_ADMIN 등록 절차는 docs/admin-authorization.md 참조.
  const loginId = __ENV.ADMIN_LOGIN_ID;
  const password = __ENV.ADMIN_PASSWORD;
  if (!loginId || !password) {
    throw new Error('setup에는 관리자 계정이 필요하다. ADMIN_LOGIN_ID/ADMIN_PASSWORD 환경변수를 넘긴다.');
  }
  const accessToken = login(loginId, password);
  const venueId = createVenue(accessToken);
  const eventId = createEvent(accessToken, venueId);

  return {
    accessToken,
    venueId,
    scheduleId: createEventSchedule(accessToken, eventId),
  };
}

export default function (data) {
  const seatNumber = `K6-${RUN_ID}-${__VU}-${__ITER}`;
  const venueSeatId = createVenueSeat(data.accessToken, data.venueId, seatNumber);
  const response = http.post(
    `${BASE_URL}/admin/schedule-seats`,
    JSON.stringify({ scheduleId: data.scheduleId, venueSeatId }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${data.accessToken}`,
      },
      tags: { name: 'create_seat' },
    },
  );

  check(response, {
    'seat created': (res) => res.status === 200,
    'seat id returned': (res) => {
      const body = parseJson(res.body);
      return body && body.data && body.data.id;
    },
  });

  sleep(1);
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

function createVenue(accessToken) {
  const response = http.post(
    `${BASE_URL}/admin/venues`,
    JSON.stringify({ name: `K6-SEAT-VENUE-${RUN_ID}`, address: 'k6' }),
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

function createVenueSeat(accessToken, venueId, seatNumber) {
  const response = http.post(
    `${BASE_URL}/admin/venues/${venueId}/seats`,
    JSON.stringify({
      section: 'A',
      rowName: '1',
      seatNumber,
      x: 100 + (__ITER * 28),
      y: 80,
      seatType: 'NORMAL',
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
      },
      tags: { name: 'create_venue_seat' },
    },
  );

  check(response, {
    'venue seat created': (res) => res.status === 200,
  });

  const body = parseJson(response.body);
  if (!body || !body.data || !body.data.id) {
    throw new Error(`Failed to create venue seat: ${response.status} ${response.body}`);
  }

  return body.data.id;
}

function createEvent(accessToken, venueId) {
  const response = http.post(
    `${BASE_URL}/admin/events`,
    JSON.stringify({ venueId, title: `K6-SEAT-EVENT-${RUN_ID}` }),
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
  const startsAt = new Date(Date.now() + 60 * 60 * 1000);
  const endsAt = new Date(startsAt.getTime() + 2 * 60 * 60 * 1000);
  const response = http.post(
    `${BASE_URL}/admin/event-schedules`,
    JSON.stringify({
      eventId,
      startsAt: startsAt.toISOString().slice(0, 19),
      endsAt: endsAt.toISOString().slice(0, 19),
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

function parseJson(value) {
  try {
    return JSON.parse(value);
  } catch (error) {
    return null;
  }
}

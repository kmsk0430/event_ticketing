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

export default function () {
  const seatNumber = `K6-${RUN_ID}-${__VU}-${__ITER}`;
  const response = http.post(
    `${BASE_URL}/seats`,
    JSON.stringify({ seatNumber }),
    {
      headers: { 'Content-Type': 'application/json' },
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

function parseJson(value) {
  try {
    return JSON.parse(value);
  } catch (error) {
    return null;
  }
}

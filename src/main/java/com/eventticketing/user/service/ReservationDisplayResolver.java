package com.eventticketing.user.service;

import com.eventticketing.core.reservation.Reservation;

import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.user.dto.reservation.ReservationDisplay;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 예약 목록/결제 목록 화면에 필요한 표시 정보를 예약 단위로 조합한다.
 * 예약이 들고 있는 scheduleId/scheduleSeatId를 id 집합으로 모아 한 번에 조회(배치)하여
 * 항목마다 개별 쿼리가 나가는 N+1을 피한다. 조회 실패(참조 데이터 없음)는 null로 둔다.
 */
@Component
@RequiredArgsConstructor
public class ReservationDisplayResolver {

    private final EventScheduleRepository eventScheduleRepository;
    private final EventRepository eventRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;

    public Map<Long, ReservationDisplay> resolve(List<Reservation> reservations) {
        if (reservations.isEmpty()) {
            return Map.of();
        }

        Set<Long> scheduleIds = reservations.stream()
                .map(Reservation::getScheduleId)
                .collect(Collectors.toSet());
        Set<Long> scheduleSeatIds = reservations.stream()
                .flatMap(reservation -> reservation.getScheduleSeatIds().stream())
                .collect(Collectors.toSet());

        Map<Long, EventSchedule> schedules = indexById(
                eventScheduleRepository.findAllById(scheduleIds), EventSchedule::getId);
        Set<Long> eventIds = schedules.values().stream()
                .map(EventSchedule::getEventId)
                .collect(Collectors.toSet());
        Map<Long, Event> events = indexById(eventRepository.findAllById(eventIds), Event::getId);
        Map<Long, ScheduleSeat> seats = indexById(
                scheduleSeatRepository.findAllById(scheduleSeatIds), ScheduleSeat::getId);

        Map<Long, ReservationDisplay> displays = new HashMap<>();
        for (Reservation reservation : reservations) {
            EventSchedule schedule = schedules.get(reservation.getScheduleId());
            Event event = schedule == null ? null : events.get(schedule.getEventId());
            ScheduleSeat seat = seats.get(reservation.getScheduleSeatId());

            displays.put(reservation.getId(), new ReservationDisplay(
                    event == null ? null : event.getTitle(),
                    schedule == null ? null : schedule.getStartsAt(),
                    seat == null ? null : seat.getSection(),
                    seat == null ? null : seat.getRowName(),
                    seat == null ? null : seat.getSeatNumber(),
                    seat == null ? null : seat.getSeatType(),
                    reservation.getScheduleSeatIds().stream().map(id -> {
                        ScheduleSeat item = seats.get(id);
                        return item == null ? "좌석 #" + id
                                : item.getSection() + " " + item.getRowName() + "열 " + item.getSeatNumber() + "번";
                    }).toList()
            ));
        }
        return displays;
    }

    private <T> Map<Long, T> indexById(List<T> entities, Function<T, Long> idExtractor) {
        return entities.stream().collect(Collectors.toMap(idExtractor, Function.identity()));
    }
}

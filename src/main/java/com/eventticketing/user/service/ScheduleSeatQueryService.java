package com.eventticketing.user.service;

import java.time.LocalDateTime;
import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.user.dto.scheduleseat.ScheduleSeatResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScheduleSeatQueryService {

    private final ScheduleSeatRepository scheduleSeatRepository;
    private final EventScheduleRepository eventScheduleRepository;

    public List<ScheduleSeatResponse> getSeats(Long scheduleId) {
        // 활성 회차·이벤트인지와 판매 마감(시작 시각 경과)을 한 번의 조회로 판정한다.
        LocalDateTime startsAt = eventScheduleRepository.findBookableStartsAtById(scheduleId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND));
        if (!startsAt.isAfter(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_CLOSED);
        }

        return scheduleSeatRepository.findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(scheduleId).stream()
                .map(ScheduleSeatResponse::from)
                .toList();
    }
}

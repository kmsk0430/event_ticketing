package com.eventticketing.user.service;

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
        if (!eventScheduleRepository.existsBookableById(scheduleId)) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
        }

        return scheduleSeatRepository.findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(scheduleId).stream()
                .map(ScheduleSeatResponse::from)
                .toList();
    }
}

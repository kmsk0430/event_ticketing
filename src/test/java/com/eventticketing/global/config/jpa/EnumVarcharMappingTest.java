package com.eventticketing.global.config.jpa;

import com.eventticketing.core.admin.AdminAuditLog;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntry;
import com.eventticketing.core.payment.failure.PaymentFailure;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.venue.VenueSeat;
import jakarta.persistence.Convert;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EnumVarcharMappingTest {

    private static final List<Class<?>> ENTITY_TYPES = List.of(
            AdminAuditLog.class,
            Member.class,
            Payment.class,
            PaymentLedgerEntry.class,
            PaymentFailure.class,
            Reservation.class,
            ScheduleSeat.class,
            VenueSeat.class
    );

    @Test
    void allPersistentEnumFieldsUseNameConverters() {
        List<Field> enumFields = ENTITY_TYPES.stream()
                .flatMap(type -> List.of(type.getDeclaredFields()).stream())
                .filter(field -> field.getType().isEnum()
                        || field.getName().equals("permissions"))
                .toList();

        assertThat(enumFields).hasSize(15);
        assertThat(enumFields)
                .allSatisfy(field -> {
                    Convert convert = field.getAnnotation(Convert.class);
                    assertThat(convert)
                            .as("%s.%s must declare @Convert", field.getDeclaringClass().getSimpleName(), field.getName())
                            .isNotNull();
                    assertThat(EnumNameConverter.class).isAssignableFrom(convert.converter());
                });
    }
}

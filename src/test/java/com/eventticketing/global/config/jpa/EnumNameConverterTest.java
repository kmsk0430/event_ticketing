package com.eventticketing.global.config.jpa;

import com.eventticketing.core.admin.AdminAuditAction;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EnumNameConverterTest {

    private final EnumConverters.AdminAuditActionConverter converter =
            new EnumConverters.AdminAuditActionConverter();

    @Test
    void convertsEnumToItsNameAndBack() {
        assertThat(converter.convertToDatabaseColumn(AdminAuditAction.SEAT_PRICE_UPDATED))
                .isEqualTo("SEAT_PRICE_UPDATED");
        assertThat(converter.convertToEntityAttribute("SEAT_PRICE_UPDATED"))
                .isEqualTo(AdminAuditAction.SEAT_PRICE_UPDATED);
    }

    @Test
    void preservesNull() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }
}

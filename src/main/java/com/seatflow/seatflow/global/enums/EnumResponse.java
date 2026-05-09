package com.seatflow.seatflow.global.enums;

public record EnumResponse<E extends Enum<E>>(String code, String label) {

    public static <E extends Enum<E> & EnumLabel> EnumResponse<E> of(E enumValue) {
        if (enumValue == null) {
            return null;
        }
        return of(enumValue, enumValue.label());
    }

    public static <E extends Enum<E>> EnumResponse<E> of(E enumValue, String label) {
        if (enumValue == null) {
            return new EnumResponse<>(null, label);
        }
        return new EnumResponse<>(enumValue.name(), label);
    }

}

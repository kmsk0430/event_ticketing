package com.seatflow.seatflow.global.response;


import com.seatflow.seatflow.global.enums.EnumLabel;

public enum ErrorCode implements EnumLabel {

    ERR5000("5xx 에러");

    private final String label;

    ErrorCode(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }

}

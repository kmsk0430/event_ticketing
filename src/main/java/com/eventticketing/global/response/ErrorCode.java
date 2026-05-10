package com.eventticketing.global.response;


import com.eventticketing.global.enums.EnumLabel;

public enum ErrorCode implements EnumLabel {

    ERR5000("5xx error");

    private final String label;

    ErrorCode(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }

}

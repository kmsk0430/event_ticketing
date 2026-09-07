package com.eventticketing.core.payment.client;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public enum TossCardCompany {
    IBK_BC("3K", "기업 BC"),
    GWANGJU_BANK("46", "광주은행"),
    LOTTE("71", "롯데카드"),
    KDB_BANK("30", "한국산업은행"),
    BC("31", "BC카드"),
    SAMSUNG("51", "삼성카드"),
    SAEMAUL("38", "새마을금고"),
    SHINHAN("41", "신한카드"),
    SHINHYEOP("62", "신협"),
    CITI("36", "씨티카드"),
    WOORI_BC("33", "우리BC카드"),
    WOORI("W1", "우리카드"),
    POST("37", "우체국예금보험"),
    SAVING_BANK("39", "저축은행중앙회"),
    JEONBUK_BANK("35", "전북은행"),
    JEJU_BANK("42", "제주은행"),
    KAKAO_BANK("15", "카카오뱅크"),
    K_BANK("3A", "케이뱅크"),
    TOSS_BANK("24", "토스뱅크"),
    HANA("21", "하나카드"),
    HYUNDAI("61", "현대카드"),
    KOOKMIN("11", "KB국민카드"),
    NONGHYEOP("91", "NH농협카드"),
    SUHYEOP("34", "Sh수협은행"),
    DINERS("6D", "다이너스 클럽"),
    MASTER("4M", "마스터카드"),
    UNIONPAY("3C", "유니온페이"),
    AMEX("7A", "아메리칸 익스프레스"),
    JCB("4J", "JCB"),
    VISA("4V", "VISA");

    private static final Map<String, TossCardCompany> COMPANIES_BY_CODE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(TossCardCompany::code, Function.identity()));

    private final String code;
    private final String displayName;

    TossCardCompany(String code, String displayName) {
        this.code = code;
        this.displayName = displayName;
    }

    public String code() {
        return code;
    }

    public String displayName() {
        return displayName;
    }

    public static String displayNameOf(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        TossCardCompany company = COMPANIES_BY_CODE.get(code);
        return company == null ? code : company.displayName;
    }
}

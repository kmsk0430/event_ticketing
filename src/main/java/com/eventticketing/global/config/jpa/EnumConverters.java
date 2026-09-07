package com.eventticketing.global.config.jpa;

import com.eventticketing.core.admin.AdminAuditAction;
import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryType;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.core.venue.VenueSeatType;

public final class EnumConverters {

    private EnumConverters() {
    }

    public static final class AdminAuditActionConverter extends EnumNameConverter<AdminAuditAction> {
        public AdminAuditActionConverter() { super(AdminAuditAction.class); }
    }

    public static final class AdminPermissionConverter extends EnumNameConverter<AdminPermission> {
        public AdminPermissionConverter() { super(AdminPermission.class); }
    }

    public static final class MemberRoleConverter extends EnumNameConverter<MemberRole> {
        public MemberRoleConverter() { super(MemberRole.class); }
    }

    public static final class MemberStatusConverter extends EnumNameConverter<MemberStatus> {
        public MemberStatusConverter() { super(MemberStatus.class); }
    }

    public static final class PaymentCancellationTypeConverter extends EnumNameConverter<PaymentCancellationType> {
        public PaymentCancellationTypeConverter() { super(PaymentCancellationType.class); }
    }

    public static final class PaymentProviderConverter extends EnumNameConverter<PaymentProvider> {
        public PaymentProviderConverter() { super(PaymentProvider.class); }
    }

    public static final class PaymentLedgerEntryTypeConverter extends EnumNameConverter<PaymentLedgerEntryType> {
        public PaymentLedgerEntryTypeConverter() { super(PaymentLedgerEntryType.class); }
    }

    public static final class PaymentStatusConverter extends EnumNameConverter<PaymentStatus> {
        public PaymentStatusConverter() { super(PaymentStatus.class); }
    }

    public static final class PaymentFailureTypeConverter extends EnumNameConverter<PaymentFailureType> {
        public PaymentFailureTypeConverter() { super(PaymentFailureType.class); }
    }

    public static final class ReservationStatusConverter extends EnumNameConverter<ReservationStatus> {
        public ReservationStatusConverter() { super(ReservationStatus.class); }
    }

    public static final class ScheduleSeatStatusConverter extends EnumNameConverter<ScheduleSeatStatus> {
        public ScheduleSeatStatusConverter() { super(ScheduleSeatStatus.class); }
    }

    public static final class VenueSeatTypeConverter extends EnumNameConverter<VenueSeatType> {
        public VenueSeatTypeConverter() { super(VenueSeatType.class); }
    }
}

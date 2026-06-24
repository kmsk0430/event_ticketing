package com.eventticketing.domain.payment.client;

import com.eventticketing.domain.payment.gateway.PaymentConfirmResult;
import com.eventticketing.domain.payment.gateway.PaymentCancelResult;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.domain.payment.gateway.PaymentLookupResult;
import com.eventticketing.dto.payment.TossCancelRequest;
import com.eventticketing.dto.payment.TossConfirmRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Component
public class TossPaymentClient implements PaymentGateway {

    private final RestClient restClient;
    private final String secretKey;

    public TossPaymentClient(
            RestClient.Builder restClientBuilder,
            @Value("${payment.toss.secret-key:}") String secretKey
    ) {
        this.restClient = restClientBuilder
                .baseUrl("https://api.tosspayments.com")
                .build();
        this.secretKey = secretKey;
    }

    @Override
    public PaymentConfirmResult confirm(String paymentKey, String orderId, Long amount) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Toss secret key is not configured.");
        }

        TossConfirmRequest request = new TossConfirmRequest(paymentKey, orderId, amount);

        return restClient.post()
                .uri("/v1/payments/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
                .body(request)
                .retrieve()
                .body(PaymentConfirmResult.class);
    }

    @Override
    public PaymentLookupResult getPayment(String paymentKey) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Toss secret key is not configured.");
        }

        try {
            TossPaymentLookupResponse response = restClient.get()
                    .uri("/v1/payments/{paymentKey}", paymentKey)
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
                    .retrieve()
                    .body(TossPaymentLookupResponse.class);

            if (response == null) {
                return new PaymentLookupResult(paymentKey, null, null, PaymentGatewayStatus.UNKNOWN);
            }
            return new PaymentLookupResult(
                    response.paymentKey(),
                    response.orderId(),
                    response.totalAmount(),
                    parseStatus(response.status())
            );
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode() == HttpStatus.NOT_FOUND) {
                return new PaymentLookupResult(paymentKey, null, null, PaymentGatewayStatus.NOT_FOUND);
            }
            throw exception;
        }
    }

    @Override
    public PaymentCancelResult cancel(String paymentKey, String cancelReason) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Toss secret key is not configured.");
        }

        TossCancelRequest request = new TossCancelRequest(cancelReason);

        return restClient.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
                .body(request)
                .retrieve()
                .body(PaymentCancelResult.class);
    }

    private String authorizationHeader() {
        String token = Base64.getEncoder()
                .encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));
        return "Basic " + token;
    }

    private PaymentGatewayStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return PaymentGatewayStatus.UNKNOWN;
        }
        try {
            return PaymentGatewayStatus.valueOf(status);
        } catch (IllegalArgumentException exception) {
            return PaymentGatewayStatus.UNKNOWN;
        }
    }

    private record TossPaymentLookupResponse(
            String paymentKey,
            String orderId,
            Long totalAmount,
            String status
    ) {
    }
}

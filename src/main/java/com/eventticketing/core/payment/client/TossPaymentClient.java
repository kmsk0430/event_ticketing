package com.eventticketing.core.payment.client;

import com.eventticketing.core.payment.gateway.PaymentConfirmResult;
import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.payment.gateway.PaymentMethodDetails;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.client.TossCancelRequest;
import com.eventticketing.core.payment.client.TossConfirmRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.Base64;

@Component
@Profile("!e2e")
public class TossPaymentClient implements PaymentGateway {

    private final RestClient restClient;
    private final String secretKey;

    @Autowired
    public TossPaymentClient(
            RestClient.Builder restClientBuilder,
            @Value("${payment.toss.secret-key:}") String secretKey,
            @Value("${payment.toss.connect-timeout:3s}") Duration connectTimeout,
            @Value("${payment.toss.read-timeout:5s}") Duration readTimeout
    ) {
        this(buildRestClient(restClientBuilder, connectTimeout, readTimeout), secretKey);
    }

    private static RestClient buildRestClient(
            RestClient.Builder restClientBuilder,
            Duration connectTimeout,
            Duration readTimeout
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);
        return restClientBuilder
                .baseUrl("https://api.tosspayments.com")
                .requestFactory(requestFactory)
                .build();
    }

    TossPaymentClient(RestClient restClient, String secretKey) {
        this.restClient = restClient;
        this.secretKey = secretKey;
    }

    @Override
    public PaymentConfirmResult confirm(String paymentKey, String orderId, Long amount) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Toss secret key is not configured.");
        }

        TossConfirmRequest request = new TossConfirmRequest(paymentKey, orderId, amount);

        TossPaymentResponse response;
        try {
            response = restClient.post()
                    .uri("/v1/payments/confirm")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
                    .body(request)
                    .retrieve()
                    .body(TossPaymentResponse.class);
        } catch (ResourceAccessException exception) {
            throw uncertain("confirm", exception);
        }

        if (response == null) {
            throw new IllegalStateException("Toss confirm response is empty.");
        }
        return new PaymentConfirmResult(
                response.paymentKey(),
                response.orderId(),
                response.totalAmount(),
                toMethodDetails(response)
        );
    }

    @Override
    public PaymentLookupResult getPayment(String paymentKey) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Toss secret key is not configured.");
        }

        try {
            TossPaymentResponse response = restClient.get()
                    .uri("/v1/payments/{paymentKey}", paymentKey)
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
                    .retrieve()
                    .body(TossPaymentResponse.class);

            if (response == null) {
                return new PaymentLookupResult(paymentKey, null, null, PaymentGatewayStatus.UNKNOWN);
            }
            return new PaymentLookupResult(
                    response.paymentKey(),
                    response.orderId(),
                    response.totalAmount(),
                    parseStatus(response.status()),
                    toMethodDetails(response)
            );
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode() == HttpStatus.NOT_FOUND) {
                return new PaymentLookupResult(paymentKey, null, null, PaymentGatewayStatus.NOT_FOUND);
            }
            throw exception;
        } catch (ResourceAccessException exception) {
            throw uncertain("lookup", exception);
        }
    }

    @Override
    public PaymentCancelResult cancel(String paymentKey, String cancelReason, String idempotencyKey) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Toss secret key is not configured.");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Toss cancellation idempotency key is required.");
        }

        TossCancelRequest request = new TossCancelRequest(cancelReason);

        try {
            TossPaymentResponse response = restClient.post()
                    .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
                    .header("Idempotency-Key", idempotencyKey)
                    .body(request)
                    .retrieve()
                    .body(TossPaymentResponse.class);
            if (response == null) {
                throw new IllegalStateException("Toss cancel response is empty.");
            }
            return new PaymentCancelResult(
                    response.paymentKey(),
                    response.orderId(),
                    response.totalAmount(),
                    parseStatus(response.status())
            );
        } catch (ResourceAccessException exception) {
            throw uncertain("cancel", exception);
        }
    }

    private PaymentGatewayUncertainException uncertain(String operation, ResourceAccessException cause) {
        return new PaymentGatewayUncertainException("Toss payment " + operation + " result is uncertain.", cause);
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

    private PaymentMethodDetails toMethodDetails(TossPaymentResponse response) {
        return new PaymentMethodDetails(
                response.method(),
                response.card() == null ? null : response.card().issuerCode(),
                response.card() == null ? null : response.card().acquirerCode(),
                response.card() == null ? null : response.card().number(),
                response.card() == null ? null : response.card().cardType(),
                response.card() == null ? null : response.card().installmentPlanMonths(),
                response.receipt() == null ? null : response.receipt().url(),
                response.approvedAt(),
                response.easyPay() == null ? null : response.easyPay().provider()
        );
    }

    private record TossPaymentResponse(
            String paymentKey,
            String orderId,
            Long totalAmount,
            String status,
            String method,
            TossCardResponse card,
            TossReceiptResponse receipt,
            OffsetDateTime approvedAt,
            TossEasyPayResponse easyPay
    ) {
    }

    private record TossCardResponse(
            String issuerCode,
            String acquirerCode,
            String number,
            String cardType,
            Integer installmentPlanMonths
    ) {
    }

    private record TossReceiptResponse(
            String url
    ) {
    }

    private record TossEasyPayResponse(
            String provider
    ) {
    }
}

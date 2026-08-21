package com.eventticketing.domain.payment.client;

import com.eventticketing.domain.payment.gateway.PaymentCancelResult;
import com.eventticketing.domain.payment.gateway.PaymentGatewayStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TossPaymentClientTest {

    @DisplayName("Toss 취소 Payment 응답의 최종 상태와 식별 정보를 매핑한다")
    @Test
    void cancel_mapsPaymentStatus() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.tosspayments.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentClient client = new TossPaymentClient(builder.build(), "test_secret");
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/payment-key/cancel"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "cancel-operation-id"))
                .andRespond(withSuccess("""
                        {
                          "paymentKey": "payment-key",
                          "orderId": "order-1",
                          "totalAmount": 10000,
                          "status": "CANCELED"
                        }
                        """, MediaType.APPLICATION_JSON));

        PaymentCancelResult result = client.cancel(
                "payment-key", "Customer requested refund.", "cancel-operation-id");

        assertThat(result.paymentKey()).isEqualTo("payment-key");
        assertThat(result.orderId()).isEqualTo("order-1");
        assertThat(result.totalAmount()).isEqualTo(10000L);
        assertThat(result.status()).isEqualTo(PaymentGatewayStatus.CANCELED);
        server.verify();
    }
}

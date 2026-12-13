package com.restaurantmanager.core.hr.payroll.disbursement;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PaystackPayoutProviderTest {
    private MockRestServiceServer server;
    private PaystackPayoutProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.paystack.co");
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new PaystackPayoutProvider(builder.build());
    }

    @Test
    void givenTransfer_whenSent_thenAmountInPesewasAndStatusMapped() {
        server.expect(requestTo("https://api.paystack.co/transfer")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"amount\":250050,\"currency\":\"GHS\",\"reference\":\"prl-abc-1\",\"recipient\":\"RCP_1\",\"source\":\"balance\"}"))
                .andRespond(withSuccess("{\"status\":true,\"message\":\"Transfer has been queued\",\"data\":{\"status\":\"pending\",\"transfer_code\":\"TRF_1\"}}",
                        MediaType.APPLICATION_JSON));
        PayoutProvider.TransferResult r = provider.sendTransfer("prl-abc-1", new BigDecimal("2500.50"), "GHS", "RCP_1", "Salary");
        assertThat(r.state()).isEqualTo(PayoutProvider.State.PROCESSING);
        assertThat(r.transferCode()).isEqualTo("TRF_1");
        server.verify();
    }

    @Test
    void givenClientError_whenSending_thenRejected_andServerError_thenUnknown() {
        server.expect(requestTo("https://api.paystack.co/transfer"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("{\"status\":false,\"message\":\"Insufficient balance\"}"));
        assertThatThrownBy(() -> provider.sendTransfer("r1", BigDecimal.TEN, "GHS", "RCP", "x"))
                .isInstanceOf(PayoutProvider.Rejected.class).hasMessage("Insufficient balance");
        server.reset();
        server.expect(requestTo("https://api.paystack.co/transfer")).andRespond(withServerError());
        assertThatThrownBy(() -> provider.sendTransfer("r2", BigDecimal.TEN, "GHS", "RCP", "x")).isInstanceOf(PayoutProvider.Unavailable.class);
    }

    @Test
    void givenVerify_whenNotFound_thenEmpty_andStatusesMapped() {
        server.expect(requestTo("https://api.paystack.co/transfer/verify/missing"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body("{\"status\":false,\"message\":\"Transfer not found\"}"));
        assertThat(provider.verifyTransfer("missing")).isEmpty();
        server.reset();
        server.expect(requestTo("https://api.paystack.co/transfer/verify/done"))
                .andRespond(withSuccess("{\"status\":true,\"data\":{\"status\":\"reversed\"}}", MediaType.APPLICATION_JSON));
        assertThat(provider.verifyTransfer("done")).get().extracting(PayoutProvider.TransferResult::state).isEqualTo(PayoutProvider.State.REVERSED);
        server.reset();
        server.expect(requestTo("https://api.paystack.co/transfer/verify/otp"))
                .andRespond(withSuccess("{\"status\":true,\"data\":{\"status\":\"otp\"}}", MediaType.APPLICATION_JSON));
        PayoutProvider.TransferResult otp = provider.verifyTransfer("otp").orElseThrow();
        assertThat(otp.state()).isEqualTo(PayoutProvider.State.PROCESSING);
        assertThat(otp.message()).contains("OTP");
    }

    @Test
    void givenNetworks_whenMapped_thenPaystackCodes() {
        assertThat(PaystackPayoutProvider.momoCode("MTN")).contains("MTN");
        assertThat(PaystackPayoutProvider.momoCode("Telecel")).contains("VOD");
        assertThat(PaystackPayoutProvider.momoCode("AirtelTigo")).contains("ATL");
        assertThat(PaystackPayoutProvider.momoCode("AT")).contains("ATL");
        assertThat(PaystackPayoutProvider.momoCode("Unknown")).isEmpty();
    }
}

package com.restaurantmanager.core.hr.payroll;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.HrIntegrationTestSupport;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.hr.payroll.disbursement.DisbursementService;
import com.restaurantmanager.core.hr.payroll.disbursement.PayoutProvider;
import com.restaurantmanager.core.hr.payroll.disbursement.PayoutProvider.State;
import com.restaurantmanager.core.hr.payroll.disbursement.PayoutProvider.TransferResult;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payroll disbursement through a payout provider (mocked here: no real money moves in tests). */
class HrPayrollDisbursementIntegrationTest extends HrIntegrationTestSupport {
    private static final ZoneId ZONE = ZoneId.of("Africa/Accra");

    @MockBean
    private PayoutProvider provider;
    @Autowired
    private DisbursementService disbursements;
    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper();
    private BranchEntity accra;
    private UserEntity admin;
    private UserEntity clerk;
    private UUID chef;
    private UUID cook;
    private UUID waiter;

    @BeforeEach
    void setUpData() throws Exception {
        reset(provider);
        when(provider.name()).thenReturn("paystack");
        when(provider.configured()).thenReturn(true);
        when(provider.mobileMoneyCode(anyString())).thenAnswer(a -> "MTN".equals(a.getArgument(0)) ? Optional.of("MTN") : Optional.empty());
        when(provider.createRecipient(any())).thenReturn("RCP_test");

        accra = branch("ACC");
        admin = staff("Owner", Role.ADMIN, null);
        clerk = staff("Payroll Clerk", Role.CASHIER, accra);
        grant(clerk, HrPermission.PAYROLL_VIEW, HrPermission.PAYROLL_PROCESS, HrPermission.PAYROLL_PAY, HrPermission.EMPLOYEE_VIEW);
        chef = createEmployee(admin, "Kwesi", "Chef", accra);
        cook = createEmployee(admin, "Ama", "Cook", accra);
        waiter = createEmployee(admin, "Yaw", "Waiter", accra);
        for (UUID e : new UUID[]{chef, cook, waiter}) {
            String id = json(postJson("/hr/employees/" + e + "/contracts", Map.of("contractType", "PERMANENT", "startDate", "2025-01-15",
                    "salaryType", "MONTHLY", "salaryAmount", "3000.00", "weeklyHours", 40), admin).andExpect(status().isCreated())).get("id").asText();
            postJson("/hr/contracts/" + id + "/activate", Map.of(), admin).andExpect(status().isOk());
        }
        putJson("/hr/employees/" + chef + "/payout", bank("1234567890123"), admin).andExpect(status().isOk());
        putJson("/hr/employees/" + cook + "/payout", Map.of("method", "MOBILE_MONEY", "momoNetwork", "MTN", "momoNumber", "024 400 0001"), admin)
                .andExpect(status().isOk());
        putJson("/hr/employees/" + waiter + "/payout", Map.of("method", "CASH"), admin).andExpect(status().isOk());
    }

    private Map<String, Object> bank(String number) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("method", "BANK");
        body.put("bankName", "GCB Bank");
        body.put("bankAccountName", "Kwesi Chef");
        body.put("bankAccountNumber", number);
        body.put("bankCode", "GCB");
        return body;
    }

    private String finalizedRun() throws Exception {
        LocalDate start = LocalDate.now(ZONE).minusMonths(1).withDayOfMonth(1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        String id = json(postJson("/hr/payroll-runs", Map.of("branchId", accra.getId(), "periodStart", start.toString(), "periodEnd", end.toString(),
                "payDate", end.toString()), clerk).andExpect(status().isCreated())).at("/summary/id").asText();
        postJson("/hr/payroll-runs/" + id + "/calculate", Map.of(), clerk).andExpect(status().isOk());
        postJson("/hr/payroll-runs/" + id + "/approve", Map.of(), admin).andExpect(status().isOk());
        postJson("/hr/payroll-runs/" + id + "/finalize", Map.of(), admin).andExpect(status().isOk());
        return id;
    }

    /** Builds, submits and approves a batch; returns the batch detail. */
    private JsonNode approvedBatch(String runId) throws Exception {
        JsonNode created = json(postJson("/hr/payroll/payouts", Map.of("runId", runId), clerk).andExpect(status().isCreated()));
        String id = created.at("/batch/summary/id").asText();
        postJson("/hr/payroll/payouts/" + id + "/submit", Map.of(), clerk).andExpect(status().isOk());
        BigDecimal total = new BigDecimal(created.at("/batch/summary/total").asText());
        return json(postJson("/hr/payroll/payouts/" + id + "/approve", Map.of("confirmTotal", total), admin).andExpect(status().isOk()));
    }

    private JsonNode item(JsonNode batch, String namePart) {
        for (JsonNode i : batch.get("items")) if (i.get("employeeName").asText().contains(namePart)) return i;
        throw new AssertionError("No payment for " + namePart);
    }

    private JsonNode payslip(String runId, UUID employee) throws Exception {
        for (JsonNode p : json(getJson("/hr/payroll-runs/" + runId, admin)).get("payslips")) {
            if (p.get("employeeId").asText().equals(employee.toString())) return p;
        }
        throw new AssertionError("No payslip");
    }

    private JsonNode event(String event, String reference, String status) throws Exception {
        return mapper.readTree("{\"event\":\"" + event + "\",\"data\":{\"id\":" + Math.abs(reference.hashCode() + event.hashCode())
                + ",\"reference\":\"" + reference + "\",\"status\":\"" + status + "\"}}");
    }

    @Test
    void buildApproveSend_successAndCallback_marksPaidAndEncryptsDetails() throws Exception {
        String runId = finalizedRun();
        JsonNode created = json(postJson("/hr/payroll/payouts", Map.of("runId", runId), clerk).andExpect(status().isCreated()));
        String batchId = created.at("/batch/summary/id").asText();
        // The cash-paid waiter is left out, with the reason
        assertThat(created.get("excluded")).hasSize(1);
        assertThat(created.at("/excluded/0/reason").asText()).isEqualTo("Paid in cash");
        assertThat(created.at("/batch/items")).hasSize(2);
        assertThat(created.at("/batch/items").toString()).doesNotContain("1234567890123").contains("****0123");
        BigDecimal total = new BigDecimal(created.at("/batch/summary/total").asText());

        // Approval: only once submitted, not by the preparer, and only with the right total
        postJson("/hr/payroll/payouts/" + batchId + "/approve", Map.of("confirmTotal", total), admin).andExpect(status().isConflict());
        postJson("/hr/payroll/payouts/" + batchId + "/submit", Map.of(), clerk).andExpect(status().isOk());
        postJson("/hr/payroll/payouts/" + batchId + "/approve", Map.of("confirmTotal", total), clerk).andExpect(status().isForbidden());
        postJson("/hr/payroll/payouts/" + batchId + "/approve", Map.of("confirmTotal", total.add(BigDecimal.ONE)), admin).andExpect(status().isBadRequest());
        // Nothing is sent before approval
        postJson("/hr/payroll/payouts/" + batchId + "/send", Map.of(), clerk).andExpect(status().isConflict());
        postJson("/hr/payroll/payouts/" + batchId + "/approve", Map.of("confirmTotal", total), admin)
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.status").value("APPROVED"));

        when(provider.sendTransfer(anyString(), any(), eq("GHS"), eq("RCP_test"), anyString())).thenReturn(new TransferResult(State.PROCESSING, "pending", "TRF_1", null));
        JsonNode sent = json(postJson("/hr/payroll/payouts/" + batchId + "/send", Map.of(), clerk).andExpect(status().isOk()));
        assertThat(sent.at("/summary/status").asText()).isEqualTo("PROCESSING");
        assertThat(item(sent, "Kwesi").get("status").asText()).isEqualTo("PROCESSING");
        // Pending is not paid
        assertThat(payslip(runId, chef).get("paidAt").isNull()).isTrue();
        // And cannot be marked paid by hand while the provider has it
        postJson("/hr/payroll-runs/" + runId + "/pay", Map.of("method", "BANK", "payslipIds", List.of(payslip(runId, chef).get("id").asText())), clerk)
                .andExpect(status().isConflict());

        // Provider callbacks: both succeed -> payslips paid, run and batch complete
        disbursements.onTransferEvent(event("transfer.success", item(sent, "Kwesi").get("reference").asText(), "success"));
        disbursements.onTransferEvent(event("transfer.success", item(sent, "Kwesi").get("reference").asText(), "success")); // duplicate: ignored
        disbursements.onTransferEvent(event("transfer.success", item(sent, "Ama").get("reference").asText(), "success"));
        JsonNode done = json(getJson("/hr/payroll/payouts/" + batchId, admin));
        assertThat(done.at("/summary/status").asText()).isEqualTo("SUCCESSFUL");
        assertThat(done.at("/summary/paid").decimalValue()).isEqualByComparingTo(total);
        assertThat(payslip(runId, chef).get("paymentReference").asText()).startsWith("prl-");
        assertThat(payslip(runId, waiter).get("paidAt").isNull()).isTrue();
        // The waiter is paid by hand; then the run is fully paid
        postJson("/hr/payroll-runs/" + runId + "/pay", Map.of("method", "CASH"), clerk).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("PAID"));

        // Payout numbers are encrypted at rest, in the employee record and in the payment snapshot
        assertThat(jdbc.queryForObject("SELECT bank_account_number FROM hr_employees WHERE id = ?", String.class, chef)).startsWith("enc:v1:");
        assertThat(jdbc.queryForObject("SELECT momo_number FROM hr_employees WHERE id = ?", String.class, cook)).startsWith("enc:v1:");
        assertThat(jdbc.queryForList("SELECT account_number FROM hr_payout_items", String.class)).allMatch(v -> v.startsWith("enc:v1:"));
        // ...and still readable through the API for payroll staff
        getJson("/hr/employees/" + chef + "/payout", admin).andExpect(jsonPath("$.bankAccountNumber").value("1234567890123"));
        // Audit without amounts or numbers
        assertThat(auditLogRepository.findByAction(AuditAction.HR_PAYOUT_BATCH_CHANGED)).isNotEmpty()
                .noneMatch(a -> a.getMetadata() != null && (a.getMetadata().contains("3000") || a.getMetadata().contains("1234567890123")));
        assertThat(auditLogRepository.findByAction(AuditAction.HR_PAYOUT_PAYMENT_CHANGED)).isNotEmpty();
    }

    @Test
    void unknownOutcome_isCheckedBeforeAnyResend_andNeverSentTwiceWhenCheckFails() throws Exception {
        String runId = finalizedRun();
        JsonNode batch = approvedBatch(runId);
        String batchId = batch.at("/summary/id").asText();
        when(provider.sendTransfer(anyString(), any(), anyString(), anyString(), anyString()))
                .thenThrow(new PayoutProvider.Unavailable("Payout provider unreachable"));
        JsonNode sent = json(postJson("/hr/payroll/payouts/" + batchId + "/send", Map.of(), clerk).andExpect(status().isOk()));
        JsonNode chefPayment = item(sent, "Kwesi");
        assertThat(chefPayment.get("status").asText()).isEqualTo("PROCESSING");
        assertThat(chefPayment.get("statusUnknown").asBoolean()).isTrue();
        assertThat(payslip(runId, chef).get("paidAt").isNull()).isTrue();
        String reference = chefPayment.get("reference").asText();

        // The provider cannot be reached to check: nothing is resent
        when(provider.verifyTransfer(reference)).thenThrow(new PayoutProvider.Unavailable("down"));
        postJson("/hr/payroll/payouts/items/" + chefPayment.get("id").asText() + "/retry", Map.of(), clerk).andExpect(status().isServiceUnavailable());
        verify(provider, times(1)).sendTransfer(eq(reference), any(), anyString(), anyString(), anyString());

        // The check finds it succeeded after all: marked paid, not resent
        reset(provider);
        when(provider.name()).thenReturn("paystack");
        when(provider.configured()).thenReturn(true);
        when(provider.verifyTransfer(reference)).thenReturn(Optional.of(new TransferResult(State.SUCCESSFUL, "success", "TRF_9", null)));
        postJson("/hr/payroll/payouts/items/" + chefPayment.get("id").asText() + "/retry", Map.of(), clerk)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCESSFUL"));
        verify(provider, never()).sendTransfer(anyString(), any(), anyString(), anyString(), anyString());
        assertThat(payslip(runId, chef).get("paidAt").isNull()).isFalse();

        // The cook's transfer never reached the provider: resent with the same reference (cannot be paid twice)
        String cookRef = item(sent, "Ama").get("reference").asText();
        when(provider.mobileMoneyCode("MTN")).thenReturn(Optional.of("MTN"));
        when(provider.verifyTransfer(cookRef)).thenReturn(Optional.empty());
        when(provider.sendTransfer(eq(cookRef), any(), anyString(), anyString(), anyString()))
                .thenReturn(new TransferResult(State.SUCCESSFUL, "success", "TRF_10", null));
        postJson("/hr/payroll/payouts/items/" + item(sent, "Ama").get("id").asText() + "/retry", Map.of(), clerk)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCESSFUL")).andExpect(jsonPath("$.reference").value(cookRef));
        InOrder order = inOrder(provider);
        order.verify(provider).verifyTransfer(cookRef);
        order.verify(provider).sendTransfer(eq(cookRef), any(), anyString(), anyString(), anyString());
        getJson("/hr/payroll/payouts/" + batchId, admin).andExpect(jsonPath("$.summary.status").value("SUCCESSFUL"));
    }

    @Test
    void definiteFailure_retryUsesNewReference_andReversalUnpaysThePayslip() throws Exception {
        String runId = finalizedRun();
        JsonNode batch = approvedBatch(runId);
        String batchId = batch.at("/summary/id").asText();
        when(provider.sendTransfer(anyString(), any(), anyString(), anyString(), anyString()))
                .thenThrow(new PayoutProvider.Rejected("Account number is invalid"));
        JsonNode sent = json(postJson("/hr/payroll/payouts/" + batchId + "/send", Map.of(), clerk).andExpect(status().isOk()));
        assertThat(sent.at("/summary/status").asText()).isEqualTo("FAILED");
        JsonNode failed = item(sent, "Kwesi");
        assertThat(failed.get("status").asText()).isEqualTo("FAILED");
        assertThat(failed.get("failureReason").asText()).contains("invalid");
        String oldRef = failed.get("reference").asText();

        // Retry: the old reference is checked first (failed at the provider), then a new attempt with a new reference
        when(provider.verifyTransfer(oldRef)).thenReturn(Optional.of(new TransferResult(State.FAILED, "failed", null, "Invalid account")));
        // doReturn: re-stubbing with when() would call the method stubbed to throw above
        doReturn(new TransferResult(State.SUCCESSFUL, "success", "TRF_2", null))
                .when(provider).sendTransfer(anyString(), any(), anyString(), anyString(), anyString());
        JsonNode retried = json(postJson("/hr/payroll/payouts/items/" + failed.get("id").asText() + "/retry", Map.of(), clerk).andExpect(status().isOk()));
        assertThat(retried.get("status").asText()).isEqualTo("SUCCESSFUL");
        assertThat(retried.get("attempt").asInt()).isEqualTo(2);
        assertThat(retried.get("reference").asText()).isNotEqualTo(oldRef).endsWith("-2");
        assertThat(payslip(runId, chef).get("paymentReference").asText()).isEqualTo(retried.get("reference").asText());

        // The provider reverses it: the payslip is unpaid again
        disbursements.onTransferEvent(event("transfer.reversed", retried.get("reference").asText(), "reversed"));
        assertThat(payslip(runId, chef).get("paidAt").isNull()).isTrue();
        getJson("/hr/payroll/payouts/" + batchId, admin).andExpect(jsonPath("$.summary.status").value("FAILED"));

        // A failed payment can be taken out so the payslip is paid another way
        String cookPayment = item(sent, "Ama").get("id").asText();
        postJson("/hr/payroll-runs/" + runId + "/pay", Map.of("method", "MOBILE_MONEY", "payslipIds", List.of(payslip(runId, cook).get("id").asText())), clerk)
                .andExpect(status().isConflict());
        postJson("/hr/payroll/payouts/items/" + cookPayment + "/cancel", Map.of("note", "Paid in cash at the branch"), clerk)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        postJson("/hr/payroll-runs/" + runId + "/pay", Map.of("method", "CASH", "payslipIds", List.of(payslip(runId, cook).get("id").asText())), clerk)
                .andExpect(status().isOk());
    }

    @Test
    void changedPayoutDetailsAfterApproval_stopThePayment_andNoProviderMeansNothingSent() throws Exception {
        String runId = finalizedRun();
        JsonNode batch = approvedBatch(runId);
        String batchId = batch.at("/summary/id").asText();

        // Without a configured provider nothing can be sent and the batch stays approved
        when(provider.configured()).thenReturn(false);
        when(provider.unavailableReason()).thenReturn("No payout provider is configured.");
        postJson("/hr/payroll/payouts/" + batchId + "/send", Map.of(), clerk).andExpect(status().isServiceUnavailable());
        getJson("/hr/payroll/payouts/" + batchId, admin).andExpect(jsonPath("$.summary.status").value("APPROVED"))
                .andExpect(jsonPath("$.providerConfigured").value(false));
        when(provider.configured()).thenReturn(true);

        // Someone changes the chef's account after approval: that payment is stopped, nothing goes to the new account
        putJson("/hr/employees/" + chef + "/payout", bank("9999999999"), admin).andExpect(status().isOk());
        when(provider.sendTransfer(anyString(), any(), anyString(), anyString(), anyString()))
                .thenReturn(new TransferResult(State.SUCCESSFUL, "success", "TRF_3", null));
        JsonNode sent = json(postJson("/hr/payroll/payouts/" + batchId + "/send", Map.of(), clerk).andExpect(status().isOk()));
        assertThat(item(sent, "Kwesi").get("status").asText()).isEqualTo("FAILED");
        assertThat(item(sent, "Kwesi").get("failureReason").asText()).contains("changed after approval");
        assertThat(item(sent, "Ama").get("status").asText()).isEqualTo("SUCCESSFUL");
        verify(provider, times(1)).sendTransfer(anyString(), any(), anyString(), anyString(), anyString());

        // A second batch cannot include payslips already in this one
        postJson("/hr/payroll/payouts", Map.of("runId", runId), clerk).andExpect(status().isConflict());
        // Someone without the pay permission cannot build batches; the approver cannot be someone paid in it
        UserEntity viewer = staff("Viewer", Role.CASHIER, accra);
        grant(viewer, HrPermission.PAYROLL_VIEW);
        postJson("/hr/payroll/payouts", Map.of("runId", runId), viewer).andExpect(status().isForbidden());
    }
}

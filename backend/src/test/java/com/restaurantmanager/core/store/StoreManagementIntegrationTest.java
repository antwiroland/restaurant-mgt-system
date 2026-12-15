package com.restaurantmanager.core.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.audit.AuditLogRepository;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The store management brief end to end: store accounts with separate receiving and issuing duties, suppliers and
 * delivery confirmation, the three requisition approval modes, signed paper waybills, returns of consumables, and the
 * movement history and audit trail they leave behind.
 */
class StoreManagementIntegrationTest extends StoreIntegrationTestSupport {
    private static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

    @Autowired
    private AuditLogRepository auditLogRepository;

    private UserEntity receiver;
    private UserEntity issuer;
    private UserEntity reviewer;

    @BeforeEach
    void storeAccounts() {
        receiver = staff("Rex Receiver", Role.STORE, branchA);
        grant(receiver, StorePermission.presets().get("Receiving Officer").toArray(StorePermission[]::new));
        issuer = staff("Ivy Issuer", Role.STORE, branchA);
        grant(issuer, StorePermission.presets().get("Issuing Officer").toArray(StorePermission[]::new));
        reviewer = staff("Rae Reviewer", Role.STORE, branchA);
        grant(reviewer, StorePermission.presets().get("Store Reviewer").toArray(StorePermission[]::new));
    }

    // ------------------------------------------------------------ 1, 2, 4: receiving

    @Test
    void receivingOfficerRecordsAndConfirmsADeliveryThatThenAddsStock() throws Exception {
        UUID rice = item("RICE-M", "NON_RETURNABLE", kg, 10.0);
        // a store account gets only what it was granted: no automatic store permissions
        getJson("/store/requisitions?scope=issue", receiver).andExpect(status().isOk());

        JsonNode supplier = json(postJson("/store/suppliers", Map.of("name", "Golden Grains", "contactPerson", "Ama",
                "phone", "0244000000", "taxId", "C000111"), receiver).andExpect(status().isOk()));
        UUID supplierId = UUID.fromString(supplier.get("id").asText());

        Map<String, Object> line = new LinkedHashMap<>();
        line.put("itemId", rice);
        line.put("unitId", kg);
        line.put("quantityOrdered", 12);
        line.put("quantityReceived", 10);
        line.put("quantityDamaged", 1);
        line.put("quantityRejected", 0);
        line.put("unitCost", 3.0);
        line.put("remarks", "One sack torn");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestKey", "grn-m1");
        body.put("storeId", store);
        body.put("supplierId", supplierId);
        body.put("invoiceNo", "INV-900");
        body.put("deliveryNoteNo", "DN-12");
        body.put("draft", true);
        body.put("lines", List.of(line));
        JsonNode draft = json(postJson("/store/receipts", body, receiver).andExpect(status().isOk()));
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("discrepancies").asBoolean()).isTrue();
        // a draft does not move stock
        assertThat(available(rice)).isEqualByComparingTo("0");

        String id = draft.get("id").asText();
        JsonNode confirmed = json(postJson("/store/receipts/" + id + "/confirm?version=" + draft.get("version").asLong(),
                Map.of(), receiver).andExpect(status().isOk()));
        assertThat(confirmed.get("status").asText()).isEqualTo("CONFIRMED");
        // only the accepted quantity (received less damaged and rejected) enters stock
        assertThat(available(rice)).isEqualByComparingTo("9");
        // confirming again does not add stock twice
        postJson("/store/receipts/" + id + "/confirm", Map.of(), receiver).andExpect(status().isConflict());
        assertThat(available(rice)).isEqualByComparingTo("9");

        // the same supplier invoice cannot be processed twice
        body.put("requestKey", "grn-m2");
        body.put("draft", false);
        postJson("/store/receipts", body, receiver).andExpect(status().isConflict());

        // the delivery note PDF and the supplier history
        mockMvc.perform(get("/store/receipts/" + id + "/pdf").header("Authorization", bearer(receiver)))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
        JsonNode history = json(getJson("/store/suppliers/" + supplierId, receiver).andExpect(status().isOk()));
        assertThat(history.toString()).contains("INV-900");

        // an issuing-only account cannot receive deliveries or register suppliers
        body.put("requestKey", "grn-m3");
        body.put("invoiceNo", "INV-901");
        postJson("/store/receipts", body, issuer).andExpect(status().isForbidden());
        postJson("/store/suppliers", Map.of("name", "Someone Else"), issuer).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ 3, 5, 6, 7, 8, 9, 10, 11, 12

    @Test
    void managerModeKeepsStoreFromApprovingAndIssuingCompletesOnlyWithTheSignedWaybill() throws Exception {
        UUID cups = item("CUP-M", "NON_RETURNABLE", pcs, 2.0);
        opening(cups, 20);

        JsonNode req = requisition(cups, 6);
        assertThat(req.at("/summary/approvalMode").asText()).isEqualTo("MANAGER");
        assertThat(req.at("/summary/status").asText()).isEqualTo("PENDING_APPROVAL");
        String reqId = req.at("/summary/id").asText();
        // the store cannot approve, and so cannot bypass manager approval
        postJson("/store/requisitions/" + reqId + "/approve", approval(req), reviewer).andExpect(status().isForbidden());
        // nor issue before the approval
        issue(req, "early", issuer, 6).andExpect(status().is4xxClientError());
        approve(req);

        // a receiving-only account cannot issue
        issue(req, "wrong-person", receiver, 6).andExpect(status().isForbidden());
        JsonNode wb = json(issue(req, "cups-m", issuer, 6).andExpect(status().isOk()));
        assertThat(wb.get("documentStatus").asText()).isEqualTo("AWAITING_SIGNED_COPY");
        assertThat(available(cups)).isEqualByComparingTo("14");
        String wbId = wb.get("id").asText();
        mockMvc.perform(get("/store/waybills/" + wbId + "/pdf").header("Authorization", bearer(issuer)))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));

        // fully issued, but not complete while the signed copy is outstanding
        JsonNode detail = json(getJson("/store/requisitions/" + reqId, manager).andExpect(status().isOk()));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("ISSUED");

        // someone outside the issue cannot even see the waybill, so cannot upload its signed copy
        upload(wbId, receiver).andExpect(status().isNotFound());
        JsonNode uploaded = json(upload(wbId, issuer).andExpect(status().isOk()));
        assertThat(uploaded.get("documentStatus").asText()).isEqualTo("SIGNED_COPY_UPLOADED");
        String docId = uploaded.at("/signedCopies/0/id").asText();
        mockMvc.perform(get("/store/waybills/" + wbId + "/signed-copy/" + docId).header("Authorization", bearer(manager)))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
        // the uploader cannot accept their own upload
        postJson("/store/waybills/" + wbId + "/signed-copy/review", Map.of("accept", true), issuer).andExpect(status().isForbidden());
        JsonNode done = json(postJson("/store/waybills/" + wbId + "/signed-copy/review", Map.of("accept", true), keeper)
                .andExpect(status().isOk()));
        assertThat(done.get("documentStatus").asText()).isEqualTo("COMPLETED");
        detail = json(getJson("/store/requisitions/" + reqId, manager).andExpect(status().isOk()));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("COMPLETED");

        // unused consumables come back against their original waybill line
        JsonNode lines = json(getJson("/store/returns/issued/" + wbId, issuer).andExpect(status().isOk()));
        assertThat(lines.get(0).get("qtyReturnable").decimalValue()).isEqualByComparingTo("6");
        String wbLine = lines.get(0).get("waybillItemId").asText();
        postJson("/store/returns", returnBody("ret-1", wbLine, 2, "GOOD", null), issuer).andExpect(status().isOk());
        postJson("/store/returns", returnBody("ret-2", wbLine, 1, "DAMAGED", "Cracked"), issuer).andExpect(status().isOk());
        assertThat(available(cups)).isEqualByComparingTo("16");
        assertThat(balance(cups).get("quarantine").decimalValue()).isEqualByComparingTo("1");
        // never more than was issued
        postJson("/store/returns", returnBody("ret-3", wbLine, 4, "GOOD", null), issuer).andExpect(status().isBadRequest());

        // the movement history and audit trail
        JsonNode moves = json(getJson("/store/movements?storeId=" + store + "&itemId=" + cups, manager).andExpect(status().isOk()));
        List<String> types = new ArrayList<>();
        moves.get("items").forEach(m -> types.add(m.get("type").asText()));
        assertThat(types).contains("OPENING_BALANCE", "STOCK_ISSUED", "STOCK_RETURNED");
        moves.get("items").forEach(m -> assertThat(m.get("actorName").isNull()).isFalse());
        List<String> actions = auditLogRepository.findAll().stream().map(a -> String.valueOf(a.getAction())).toList();
        assertThat(actions).contains("STORE_WAYBILL_COPY_UPLOADED", "STORE_WAYBILL_COPY_REVIEWED", "STORE_RETURN_RECORDED");
    }

    @Test
    void storeModeLetsTheStoreApproveWhatItHoldsAndNoneModeGoesStraightToIssue() throws Exception {
        UUID pans = item("PAN-M", "NON_RETURNABLE", pcs, 4.0);
        opening(pans, 5);
        JsonNode underManager = requisition(pans, 2);

        // only an admin or manager changes the mode
        JsonNode settings = json(getJson("/settings/store", manager).andExpect(status().isOk()));
        putJson("/settings/store", storeSettings(settings, "STORE"), keeper).andExpect(status().isForbidden());
        putJson("/settings/store", storeSettings(settings, "STORE"), manager).andExpect(status().isOk());

        JsonNode req = requisition(pans, 8);
        assertThat(req.at("/summary/approvalMode").asText()).isEqualTo("STORE");
        String reqId = req.at("/summary/id").asText();
        // more than the store holds cannot be approved
        postJson("/store/requisitions/" + reqId + "/approve", approval(req), reviewer).andExpect(status().isBadRequest());
        Map<String, Object> partial = Map.of("lines", List.of(Map.of("lineId", req.at("/lines/0/id").asText(), "approvedQuantity", 5)),
                "comment", "All we hold");
        JsonNode approved = json(postJson("/store/requisitions/" + reqId + "/approve", partial, reviewer).andExpect(status().isOk()));
        assertThat(approved.at("/lines/0/approvedQty").decimalValue()).isEqualByComparingTo("5");

        // the requisition raised before the change still needs a manager
        postJson("/store/requisitions/" + underManager.at("/summary/id").asText() + "/approve", approval(underManager), reviewer)
                .andExpect(status().isForbidden());

        settings = json(getJson("/settings/store", manager).andExpect(status().isOk()));
        putJson("/settings/store", storeSettings(settings, "NONE"), admin).andExpect(status().isOk());
        JsonNode direct = requisition(pans, 1);
        assertThat(direct.at("/summary/approvalMode").asText()).isEqualTo("NONE");
        assertThat(direct.at("/summary/status").asText()).isEqualTo("APPROVED");
        // the store still controls the issue
        issue(direct, "none-1", requester, 1).andExpect(status().isForbidden());
        issue(direct, "none-2", issuer, 1).andExpect(status().isOk());

        List<String> actions = auditLogRepository.findAll().stream().map(a -> String.valueOf(a.getAction())).toList();
        assertThat(actions).contains("SETTINGS_CHANGED");
    }

    // ------------------------------------------------------------ 9, 13: separation of duties and refusals

    @Test
    void theRequesterCannotIssueTheirOwnRequisitionAndOutsidersAreRefused() throws Exception {
        UUID cloths = item("CLOTH-M", "NON_RETURNABLE", pcs, 1.0);
        opening(cloths, 10);
        grant(issuer, StorePermission.REQUISITION_CREATE);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("departmentId", department);
        body.put("purpose", "Cleaning");
        body.put("lines", List.of(Map.of("itemId", cloths, "quantity", 2)));
        body.put("submit", true);
        JsonNode own = json(postJson("/store/requisitions", body, issuer).andExpect(status().isOk()));
        approve(own);
        Map<String, Object> issueBody = new LinkedHashMap<>();
        issueBody.put("requestKey", "own-1");
        issueBody.put("recipientUserId", requester.getId());
        issueBody.put("lines", List.of(Map.of("lineId", own.at("/lines/0/id").asText(), "quantity", 2)));
        postJson("/store/requisitions/" + own.at("/summary/id").asText() + "/issue", issueBody, issuer).andExpect(status().isForbidden());

        // without the permission, every store endpoint refuses
        getJson("/store/suppliers", requester).andExpect(status().isForbidden());
        postJson("/store/suppliers", Map.of("name", "X"), requester).andExpect(status().isForbidden());
        getJson("/store/receipts", requester).andExpect(status().isForbidden());
        JsonNode settings = json(getJson("/settings/store", manager).andExpect(status().isOk()));
        putJson("/settings/store", storeSettings(settings, "NONE"), issuer).andExpect(status().isForbidden());
        getJson("/store/reports/OUTSTANDING_WAYBILLS", issuer).andExpect(status().isForbidden());
        getJson("/store/reports/OUTSTANDING_WAYBILLS", manager).andExpect(status().isOk());
        getJson("/store/reports/RECEIPTS", manager).andExpect(status().isOk());
        getJson("/store/reports/SUPPLIERS", manager).andExpect(status().isOk());
    }

    // ------------------------------------------------------------ helpers

    private BigDecimal available(UUID itemId) throws Exception {
        JsonNode b = balance(itemId);
        return b == null ? BigDecimal.ZERO : b.get("available").decimalValue();
    }

    private ResultActions upload(String waybillId, UserEntity user) throws Exception {
        return mockMvc.perform(multipart("/store/waybills/" + waybillId + "/signed-copy")
                .file(new MockMultipartFile("file", "signed.pdf", "application/pdf", PDF))
                .header("Authorization", bearer(user)));
    }

    private static Map<String, Object> approval(JsonNode req) {
        List<Map<String, Object>> lines = new ArrayList<>();
        req.get("lines").forEach(l -> lines.add(Map.of("lineId", l.get("id").asText(), "approvedQuantity", l.get("requestedQty").decimalValue())));
        return Map.of("lines", lines, "comment", "OK");
    }

    private static Map<String, Object> returnBody(String key, String waybillItemId, double qty, String condition, String notes) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("waybillItemId", waybillItemId);
        line.put("quantity", qty);
        line.put("condition", condition);
        line.put("notes", notes);
        return Map.of("requestKey", key, "lines", List.of(line));
    }

    private static Map<String, Object> storeSettings(JsonNode current, String mode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requisitionApprovalMode", mode);
        body.put("requireDepartmentEndorsement", current.get("requireDepartmentEndorsement").asBoolean());
        body.put("allowSelfApproval", current.get("allowSelfApproval").asBoolean());
        body.put("requireSignedWaybill", current.get("requireSignedWaybill").asBoolean());
        body.put("defaultReturnDays", current.get("defaultReturnDays").asInt());
        body.put("expiryWarningDays", current.get("expiryWarningDays").asInt());
        body.put("version", current.at("/meta/version").isMissingNode() ? null : current.at("/meta/version").asLong());
        return body;
    }
}

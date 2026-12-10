package com.restaurantmanager.core.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.store.ledger.StockState;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.ledger.StoreMovementEntity;
import com.restaurantmanager.core.store.ledger.StoreMovementRepository;
import com.restaurantmanager.core.store.returns.ReturnObligationEntity;
import com.restaurantmanager.core.store.returns.ReturnObligationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StoreWorkflowIntegrationTest extends StoreIntegrationTestSupport {
    @Autowired
    StoreMovementRepository movementRepository;
    @Autowired
    StoreBalanceRepository balanceRepository;
    @Autowired
    ReturnObligationRepository obligationRepository;

    // ------------------------------------------------------------ items, units, opening stock

    @Test
    void createsItemAndConvertsPurchaseUnitsOnOpeningStock() throws Exception {
        UUID water = item("WATER-500", "NON_RETURNABLE", pcs, 2.5, List.of(Map.of("unitId", ctn, "factor", 12)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("itemId", water);
        body.put("quantity", 3);
        body.put("unitId", ctn);
        body.put("unitCost", 30);
        postJson("/store/stock/opening", body, keeper).andExpect(status().isOk());

        JsonNode b = balance(water);
        assertThat(b.get("available").decimalValue()).isEqualByComparingTo("36");
        assertThat(b.get("value").decimalValue()).isEqualByComparingTo("90.00");
        // opening stock may only be recorded once per store and item
        postJson("/store/stock/opening", body, keeper).andExpect(status().is4xxClientError());
        // duplicate SKU is refused, case-insensitively
        Map<String, Object> dup = new LinkedHashMap<>();
        dup.put("sku", "water-500");
        dup.put("name", "Again");
        dup.put("categoryId", category);
        dup.put("baseUnitId", pcs);
        dup.put("classification", "NON_RETURNABLE");
        postJson("/store/items", dup, admin).andExpect(status().is4xxClientError());
        // whole-number units refuse fractions
        Map<String, Object> frac = new LinkedHashMap<>(body);
        frac.put("unitId", null);
        frac.put("quantity", 1.5);
        frac.put("itemId", item("CUPS", "NON_RETURNABLE", pcs, 1.0));
        postJson("/store/stock/opening", frac, keeper).andExpect(status().isBadRequest());
    }

    @Test
    void staffWithoutItemPermissionCannotCreateItems() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sku", "X1");
        body.put("name", "X");
        body.put("categoryId", category);
        body.put("baseUnitId", pcs);
        body.put("classification", "NON_RETURNABLE");
        postJson("/store/items", body, requester).andExpect(status().isForbidden());
        postJson("/store/items", body, keeper).andExpect(status().isForbidden());
        getJson("/store/items", requester).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ requisition workflow

    @Test
    void requisitionIsApprovedThenPartiallyAndFullyIssuedWithUniqueWaybills() throws Exception {
        UUID rice = item("RICE", "NON_RETURNABLE", kg, 12.0);
        opening(rice, 50);
        JsonNode req = requisition(rice, 20);
        assertThat(req.at("/summary/status").asText()).isEqualTo("PENDING_APPROVAL");
        assertThat(req.at("/summary/number").asText()).startsWith("REQ-");
        // nothing moves until a confirmed issue
        assertThat(balance(rice).get("available").decimalValue()).isEqualByComparingTo("50");
        issue(req, "k-early", keeper, 5).andExpect(status().isConflict());

        req = approve(req);
        assertThat(req.at("/summary/status").asText()).isEqualTo("APPROVED");

        JsonNode wb1 = json(issue(req, "k1", keeper, 7.5).andExpect(status().isOk()));
        assertThat(wb1.get("number").asText()).startsWith("WB-");
        assertThat(wb1.get("requisitionNo").asText()).isEqualTo(req.at("/summary/number").asText());
        assertThat(wb1.at("/lines/0/classification").asText()).isEqualTo("NON_RETURNABLE");
        assertThat(wb1.at("/lines/0/obligationId").isNull()).isTrue();
        assertThat(balance(rice).get("available").decimalValue()).isEqualByComparingTo("42.5");
        JsonNode detail = json(getJson("/store/requisitions/" + req.at("/summary/id").asText(), manager));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("PARTIALLY_ISSUED");

        // cannot issue more than what remains approved
        issue(detail, "k2-over", keeper, 13).andExpect(status().isBadRequest());
        JsonNode wb2 = json(issue(detail, "k2", keeper, 12.5).andExpect(status().isOk()));
        assertThat(wb2.get("number").asText()).isNotEqualTo(wb1.get("number").asText());
        detail = json(getJson("/store/requisitions/" + req.at("/summary/id").asText(), manager));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("ISSUED");
        assertThat(balance(rice).get("available").decimalValue()).isEqualByComparingTo("30");
        assertThat(obligationRepository.findAll()).isEmpty();
    }

    @Test
    void rejectionNeedsAReasonAndRequestersCannotApproveTheirOwn() throws Exception {
        UUID rice = item("RICE2", "NON_RETURNABLE", kg, 12.0);
        JsonNode req = requisition(rice, 2);
        String id = req.at("/summary/id").asText();
        // the requester has no approval permission
        postJson("/store/requisitions/" + id + "/approve", Map.of("lines", List.of()), requester).andExpect(status().isForbidden());
        postJson("/store/requisitions/" + id + "/reject", Map.of("comment", " "), manager).andExpect(status().isBadRequest());
        JsonNode rejected = json(postJson("/store/requisitions/" + id + "/reject", Map.of("comment", "Not needed this week"), manager)
                .andExpect(status().isOk()));
        assertThat(rejected.at("/summary/status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("rejectionReason").asText()).isEqualTo("Not needed this week");

        // a manager who raises a requisition cannot approve it while self-approval is off
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("departmentId", department);
        body.put("purpose", "Own use");
        body.put("lines", List.of(Map.of("itemId", rice, "quantity", 1)));
        body.put("submit", true);
        JsonNode own = json(postJson("/store/requisitions", body, manager).andExpect(status().isOk()));
        postJson("/store/requisitions/" + own.at("/summary/id").asText() + "/approve",
                Map.of("lines", List.of(Map.of("lineId", own.at("/lines/0/id").asText(), "approvedQuantity", 1))), manager)
                .andExpect(status().isForbidden());
    }

    @Test
    void classificationOverrideNeedsPermissionAndReason() throws Exception {
        UUID tray = item("TRAY", "NON_RETURNABLE", pcs, 20.0);
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("itemId", tray);
        line.put("quantity", 2);
        line.put("classification", "RETURNABLE");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("departmentId", department);
        body.put("purpose", "Event");
        body.put("lines", List.of(line));
        postJson("/store/requisitions", body, requester).andExpect(status().isForbidden());
        postJson("/store/requisitions", body, manager).andExpect(status().isBadRequest());
        line.put("overrideReason", "Lent to the bar for the event");
        JsonNode req = json(postJson("/store/requisitions", body, manager).andExpect(status().isOk()));
        assertThat(req.at("/lines/0/classification").asText()).isEqualTo("RETURNABLE");
        assertThat(req.at("/lines/0/classificationOverridden").asBoolean()).isTrue();
        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction().name().equals("STORE_CLASSIFICATION_OVERRIDDEN"));
    }

    // ------------------------------------------------------------ returnables, acknowledgement, returns

    @Test
    void returnableIssueIsTrackedOnLoanUntilSignedAndReturned() throws Exception {
        UUID pot = item("POT-L", "RETURNABLE", pcs, 150.0);
        opening(pot, 10);
        JsonNode req = approve(requisition(pot, 4));
        JsonNode wb = json(issue(req, "pot-1", keeper, 4).andExpect(status().isOk()));
        assertThat(wb.get("status").asText()).isEqualTo("PENDING_ACKNOWLEDGEMENT");
        JsonNode b = balance(pot);
        assertThat(b.get("available").decimalValue()).isEqualByComparingTo("6");
        assertThat(b.get("onLoan").decimalValue()).isEqualByComparingTo("4");
        String obligation = wb.at("/lines/0/obligationId").asText();
        assertThat(wb.at("/lines/0/expectedReturnDate").asText()).isNotBlank();
        assertThat(wb.get("acknowledgementText").asText()).contains("returnable");

        // returns are refused until the recipient has signed
        postJson("/store/returns", returnBody("r0", obligation, 1, "GOOD", null), keeper).andExpect(status().isConflict());

        String wbId = wb.get("id").asText();
        JsonNode signed = json(postJson("/store/waybills/" + wbId + "/acknowledge", Map.of("signature", signature()), requester)
                .andExpect(status().isOk()));
        assertThat(signed.get("status").asText()).isEqualTo("ACKNOWLEDGED");
        assertThat(signed.get("acknowledgementMethod").asText()).isEqualTo("OWN_SESSION");
        assertThat(signed.get("contentHash").asText()).hasSize(64);
        postJson("/store/waybills/" + wbId + "/acknowledge", Map.of("signature", signature()), requester).andExpect(status().isConflict());
        // a signed waybill cannot be reversed
        postJson("/store/waybills/" + wbId + "/reverse", Map.of("reason", "oops"), manager).andExpect(status().isConflict());

        // partial return in good condition goes back to available
        postJson("/store/returns", returnBody("r1", obligation, 1, "GOOD", null), keeper).andExpect(status().isOk());
        // damaged needs a note, then goes to quarantine
        postJson("/store/returns", returnBody("r2", obligation, 1, "DAMAGED", null), keeper).andExpect(status().isBadRequest());
        postJson("/store/returns", returnBody("r2", obligation, 1, "DAMAGED", "Handle broken"), keeper).andExpect(status().isOk());
        // cannot return more than is outstanding
        postJson("/store/returns", returnBody("r3", obligation, 3, "GOOD", null), keeper).andExpect(status().isBadRequest());

        b = balance(pot);
        assertThat(b.get("available").decimalValue()).isEqualByComparingTo("7");
        assertThat(b.get("quarantine").decimalValue()).isEqualByComparingTo("1");
        assertThat(b.get("onLoan").decimalValue()).isEqualByComparingTo("2");
        ReturnObligationEntity o = obligationRepository.findById(UUID.fromString(obligation)).orElseThrow();
        assertThat(o.getStatus().name()).isEqualTo("PARTIALLY_RETURNED");
        assertThat(o.getQtyOutstanding()).isEqualByComparingTo("2");

        postJson("/store/returns", returnBody("r4", obligation, 2, "GOOD", null), keeper).andExpect(status().isOk());
        o = obligationRepository.findById(UUID.fromString(obligation)).orElseThrow();
        assertThat(o.getStatus().name()).isEqualTo("FULLY_RETURNED");
        assertLedgerMatchesBalances();
    }

    @Test
    void storekeeperCannotSignForTheRecipientWithoutTheirPin() throws Exception {
        UUID pot = item("POT-M", "RETURNABLE", pcs, 100.0);
        opening(pot, 5);
        JsonNode req = approve(requisition(pot, 1));
        // the issuer can never be the recipient
        Map<String, Object> self = new LinkedHashMap<>();
        self.put("requestKey", "self");
        self.put("recipientUserId", keeper.getId());
        self.put("lines", List.of(Map.of("lineId", req.at("/lines/0/id").asText(), "quantity", 1)));
        postJson("/store/requisitions/" + req.at("/summary/id").asText() + "/issue", self, keeper).andExpect(status().isBadRequest());

        JsonNode wb = json(issue(req, "pin-1", keeper, 1).andExpect(status().isOk()));
        String path = "/store/waybills/" + wb.get("id").asText() + "/acknowledge";
        postJson(path, Map.of("signature", signature()), keeper).andExpect(status().isBadRequest());
        postJson(path, Map.of("signature", signature(), "recipientPin", "0000"), keeper).andExpect(status().isUnauthorized());
        // someone without issue rights in the store cannot capture it at all
        postJson(path, Map.of("signature", signature(), "recipientPin", PIN), keeperB).andExpect(status().isNotFound());
        // an empty signature is refused
        postJson(path, Map.of("signature", blankSignature(), "recipientPin", PIN), keeper).andExpect(status().isBadRequest());

        JsonNode signed = json(postJson(path, Map.of("signature", signature(), "recipientPin", PIN), keeper).andExpect(status().isOk()));
        assertThat(signed.get("acknowledgementMethod").asText()).isEqualTo("RECIPIENT_PIN");
        assertThat(signed.get("signedByName").asText()).isEqualTo(requester.getName());
        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction().name().equals("PIN_FAILED"));

        // the signature image is visible to the recipient and store staff, and viewing it by others is audited
        getJson("/store/waybills/" + wb.get("id").asText() + "/signature", manager)
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction().name().equals("STORE_SIGNATURE_VIEWED"));
    }

    @Test
    void printingAndReprintingNeverMovesStock() throws Exception {
        UUID rice = item("RICE3", "NON_RETURNABLE", kg, 10.0);
        opening(rice, 10);
        JsonNode wb = json(issue(approve(requisition(rice, 2)), "p-1", keeper, 2).andExpect(status().isOk()));
        long movements = movementRepository.count();
        String id = wb.get("id").asText();
        postJson("/store/waybills/" + id + "/print", Map.of(), keeper).andExpect(jsonPath("$.printCount").value(1));
        postJson("/store/waybills/" + id + "/print", Map.of(), keeper).andExpect(jsonPath("$.printCount").value(2));
        MvcResult pdf = getJson("/store/waybills/" + id + "/pdf", keeper)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn();
        byte[] bytes = pdf.getResponse().getContentAsByteArray();
        assertThat(new String(bytes, 0, 5)).isEqualTo("%PDF-");
        assertThat(new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1)).contains("REPRINT - COPY 3");
        assertThat(movementRepository.count()).isEqualTo(movements);
        assertThat(balance(rice).get("available").decimalValue()).isEqualByComparingTo("8");
    }

    @Test
    void unsignedWaybillCanBeReversedAndStockComesBack() throws Exception {
        UUID pot = item("POT-S", "RETURNABLE", pcs, 80.0);
        UUID salt = item("SALT", "NON_RETURNABLE", kg, 3.0);
        opening(pot, 4);
        opening(salt, 10);
        JsonNode req = approve(requisition(pot, 2, salt, 3));
        JsonNode wb = json(issue(req, "rev-1", keeper, 2, 3).andExpect(status().isOk()));
        postJson("/store/waybills/" + wb.get("id").asText() + "/reverse", Map.of("reason", " "), manager).andExpect(status().isBadRequest());
        // the storekeeper preset has no reversal right
        postJson("/store/waybills/" + wb.get("id").asText() + "/reverse", Map.of("reason", "Wrong items"), keeper).andExpect(status().isForbidden());
        JsonNode reversed = json(postJson("/store/waybills/" + wb.get("id").asText() + "/reverse", Map.of("reason", "Wrong items"), manager)
                .andExpect(status().isOk()));
        assertThat(reversed.get("status").asText()).isEqualTo("REVERSED");
        assertThat(balance(pot).get("available").decimalValue()).isEqualByComparingTo("4");
        assertThat(balance(pot).get("onLoan").decimalValue()).isEqualByComparingTo("0");
        assertThat(balance(salt).get("available").decimalValue()).isEqualByComparingTo("10");
        JsonNode detail = json(getJson("/store/requisitions/" + req.at("/summary/id").asText(), manager));
        assertThat(detail.at("/summary/status").asText()).isEqualTo("APPROVED");
        assertThat(obligationRepository.findAll()).allMatch(o -> o.getStatus().name().equals("CANCELLED"));
        assertLedgerMatchesBalances();
    }

    // ------------------------------------------------------------ write-offs and overdue

    @Test
    void missingItemsAreWrittenOffOnlyWithAnotherPersonsApproval() throws Exception {
        UUID pot = item("POT-W", "RETURNABLE", pcs, 120.0);
        opening(pot, 3);
        JsonNode wb = json(issue(approve(requisition(pot, 2)), "wo-1", keeper, 2).andExpect(status().isOk()));
        postJson("/store/waybills/" + wb.get("id").asText() + "/acknowledge", Map.of("signature", signature()), requester).andExpect(status().isOk());
        String obligation = wb.at("/lines/0/obligationId").asText();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "OBLIGATION");
        body.put("obligationId", obligation);
        body.put("quantity", 1);
        body.put("kind", "MISSING");
        body.put("reason", "Not found after event");
        JsonNode wo = json(postJson("/store/write-offs", body, keeper).andExpect(status().isOk()));
        assertThat(wo.get("status").asText()).isEqualTo("PENDING_APPROVAL");
        assertThat(wo.get("responsibleUserName").asText()).isEqualTo(requester.getName());
        // reported quantity cannot then also be returned
        postJson("/store/returns", returnBody("x1", obligation, 2, "GOOD", null), keeper).andExpect(status().isBadRequest());
        // storekeepers cannot approve; nor can the person who reported it
        postJson("/store/write-offs/" + wo.get("id").asText() + "/approve", Map.of("comment", "ok"), keeper).andExpect(status().isForbidden());

        JsonNode approved = json(postJson("/store/write-offs/" + wo.get("id").asText() + "/approve", Map.of("comment", "Charge to kitchen"), manager)
                .andExpect(status().isOk()));
        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");
        assertThat(approved.get("decidedByName").asText()).isEqualTo(manager.getName());
        ReturnObligationEntity o = obligationRepository.findById(UUID.fromString(obligation)).orElseThrow();
        assertThat(o.getQtyWrittenOff()).isEqualByComparingTo("1");
        assertThat(o.getQtyOutstanding()).isEqualByComparingTo("1");
        assertThat(balance(pot).get("onLoan").decimalValue()).isEqualByComparingTo("1");

        postJson("/store/returns", returnBody("x2", obligation, 1, "GOOD", null), keeper).andExpect(status().isOk());
        o = obligationRepository.findById(UUID.fromString(obligation)).orElseThrow();
        assertThat(o.getStatus().name()).isEqualTo("CLOSED_WITH_WRITE_OFF");
        assertLedgerMatchesBalances();
    }

    @Test
    void overdueReturnablesAreListedAndNeverClearedAutomatically() throws Exception {
        UUID pot = item("POT-O", "RETURNABLE", pcs, 50.0);
        opening(pot, 2);
        JsonNode wb = json(issue(approve(requisition(pot, 1)), "od-1", keeper, 1).andExpect(status().isOk()));
        ReturnObligationEntity o = obligationRepository.findById(UUID.fromString(wb.at("/lines/0/obligationId").asText())).orElseThrow();
        o.setExpectedReturnDate(LocalDate.now().minusDays(3));
        obligationRepository.save(o);

        JsonNode overdue = json(getJson("/store/obligations?state=overdue", manager).andExpect(status().isOk()));
        assertThat(overdue.get("total").asInt()).isEqualTo(1);
        assertThat(overdue.at("/items/0/daysOverdue").asLong()).isGreaterThanOrEqualTo(2);
        JsonNode mine = json(getJson("/store/obligations?mine=true", requester).andExpect(status().isOk()));
        assertThat(mine.get("total").asInt()).isEqualTo(1);
        JsonNode dash = json(getJson("/store/dashboard", manager).andExpect(status().isOk()));
        assertThat(dash.at("/totals/overdueReturnables").asInt()).isEqualTo(1);
        assertThat(obligationRepository.findById(o.getId()).orElseThrow().getQtyOutstanding()).isEqualByComparingTo("1");
    }

    // ------------------------------------------------------------ integrity

    @Test
    void stockNeverGoesNegative() throws Exception {
        UUID oil = item("OIL", "NON_RETURNABLE", kg, 25.0);
        opening(oil, 3);
        JsonNode req = approve(requisition(oil, 5));
        issue(req, "neg-1", keeper, 5).andExpect(status().isConflict());
        assertThat(balance(oil).get("available").decimalValue()).isEqualByComparingTo("3");
        Map<String, Object> adj = new LinkedHashMap<>();
        adj.put("storeId", store);
        adj.put("itemId", oil);
        adj.put("type", "WASTAGE");
        adj.put("quantity", 4);
        adj.put("reason", "Spilled");
        postJson("/store/stock/adjustments", adj, manager).andExpect(status().isConflict());
        assertLedgerMatchesBalances();
    }

    @Test
    void repeatedIssueRequestIsRecordedOnce() throws Exception {
        UUID oil = item("OIL2", "NON_RETURNABLE", kg, 25.0);
        opening(oil, 10);
        JsonNode req = approve(requisition(oil, 4));
        JsonNode first = json(issue(req, "same-key", keeper, 2).andExpect(status().isOk()));
        JsonNode again = json(issue(req, "same-key", keeper, 2).andExpect(status().isOk()));
        assertThat(again.get("id").asText()).isEqualTo(first.get("id").asText());
        assertThat(balance(oil).get("available").decimalValue()).isEqualByComparingTo("8");
    }

    @Test
    void otherBranchesCannotSeeOrIssue() throws Exception {
        UUID oil = item("OIL3", "NON_RETURNABLE", kg, 25.0);
        opening(oil, 10);
        JsonNode req = approve(requisition(oil, 1));
        getJson("/store/requisitions/" + req.at("/summary/id").asText(), keeperB).andExpect(status().isNotFound());
        issue(req, "b-1", keeperB, 1).andExpect(status().isNotFound());
        JsonNode list = json(getJson("/store/balances", keeperB).andExpect(status().isOk()));
        assertThat(list.get("total").asInt()).isZero();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", store);
        body.put("itemId", oil);
        body.put("quantity", 5);
        postJson("/store/stock/opening", body, keeperB).andExpect(status().isNotFound());
    }

    @Test
    void concurrentIssuesCannotOverdrawStock() throws Exception {
        UUID oil = item("OIL4", "NON_RETURNABLE", kg, 25.0);
        opening(oil, 10);
        List<JsonNode> reqs = new ArrayList<>();
        for (int i = 0; i < 4; i++) reqs.add(approve(requisition(oil, 4)));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            JsonNode req = reqs.get(i);
            String key = "c-" + i;
            Callable<Integer> call = () -> {
                start.await();
                return issue(req, key, keeper, 4).andReturn().getResponse().getStatus();
            };
            results.add(pool.submit(call));
        }
        start.countDown();
        int ok = 0;
        for (Future<Integer> f : results) {
            int code = f.get();
            if (code == 200) ok++;
            else assertThat(code).isEqualTo(409);
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(2);
        assertThat(balance(oil).get("available").decimalValue()).isEqualByComparingTo("2");
        assertLedgerMatchesBalances();
    }

    @Test
    void reportsExportAsCsvExcelAndPdf() throws Exception {
        UUID oil = item("OIL5", "NON_RETURNABLE", kg, 25.0);
        opening(oil, 10);
        JsonNode table = json(getJson("/store/reports/STOCK_BALANCE", manager).andExpect(status().isOk()));
        assertThat(table.get("rows").size()).isEqualTo(1);
        String csv = getJson("/store/reports/STOCK_BALANCE/export?format=CSV", manager).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("OIL5");
        byte[] xlsx = getJson("/store/reports/MOVEMENTS/export?format=XLSX", manager).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(xlsx, 0, 2)).isEqualTo("PK");
        byte[] pdf = getJson("/store/reports/OUTSTANDING_RETURNABLES/export?format=PDF", manager).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        getJson("/store/reports/STOCK_BALANCE", keeper).andExpect(status().isForbidden());
    }

    @Test
    void accessEndpointReportsEffectivePermissions() throws Exception {
        JsonNode me = json(getJson("/store/me/access", requester).andExpect(status().isOk()));
        assertThat(me.get("permissions")).hasSize(1);
        assertThat(me.get("permissions").get(0).asText()).isEqualTo("store.requisition.create");
        JsonNode grants = json(putJson("/store/access/grants/" + requester.getId(),
                Map.of("permissions", List.of("store.view", "store.requisition.endorse")), admin).andExpect(status().isOk()));
        assertThat(grants.get("grantedPermissions")).hasSize(2);
        putJson("/store/access/grants/" + requester.getId(), Map.of("permissions", List.of("store.view")), manager)
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ helpers

    private Map<String, Object> returnBody(String key, String obligation, double qty, String condition, String notes) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("obligationId", obligation);
        line.put("quantity", qty);
        line.put("condition", condition);
        line.put("notes", notes);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestKey", key);
        body.put("lines", List.of(line));
        return body;
    }

    private static String blankSignature() throws Exception {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(200, 80, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, 200, 80);
        g.dispose();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** Every balance equals the sum of its ledger lines, state by state. */
    private void assertLedgerMatchesBalances() {
        List<StoreMovementEntity> movements = movementRepository.findAll();
        for (StoreBalanceEntity b : balanceRepository.findAll()) {
            for (StockState state : StockState.values()) {
                BigDecimal sum = movements.stream()
                        .filter(m -> m.getStoreId().equals(b.getStoreId()) && m.getItemId().equals(b.getItemId()) && m.getStockState() == state)
                        .map(StoreMovementEntity::getQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
                assertThat(sum).as("%s %s", b.getItemId(), state).isEqualByComparingTo(b.get(state));
            }
        }
    }
}

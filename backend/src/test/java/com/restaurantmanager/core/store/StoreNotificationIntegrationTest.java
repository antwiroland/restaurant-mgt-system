package com.restaurantmanager.core.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.notification.center.UserNotificationEntity;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Store notifications follow the approval mode and the people's real store access: approvers only when an approval is
 * needed, issuers of the requisition's store once it may be issued, the requester and the waybill recipient after.
 */
class StoreNotificationIntegrationTest extends StoreIntegrationTestSupport {
    private UserEntity issuer;
    private UserEntity reviewer;

    @BeforeEach
    void storeAccounts() {
        issuer = staff("Ivy Issuer", Role.STORE, branchA);
        grant(issuer, StorePermission.presets().get("Issuing Officer").toArray(StorePermission[]::new));
        reviewer = staff("Rae Reviewer", Role.STORE, branchA);
        grant(reviewer, StorePermission.presets().get("Store Reviewer").toArray(StorePermission[]::new));
    }

    private List<UserNotificationEntity> of(UserEntity user, NotificationType type) {
        return userNotificationRepository.findAll().stream()
                .filter(n -> n.getRecipientUserId().equals(user.getId()) && n.getType() == type).toList();
    }

    private List<UserNotificationEntity> ofType(NotificationType type) {
        return userNotificationRepository.findAll().stream().filter(n -> n.getType() == type).toList();
    }

    private void mode(String mode) throws Exception {
        JsonNode current = json(getJson("/settings/store", manager).andExpect(status().isOk()));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requisitionApprovalMode", mode);
        body.put("requireDepartmentEndorsement", current.get("requireDepartmentEndorsement").asBoolean());
        body.put("allowSelfApproval", current.get("allowSelfApproval").asBoolean());
        body.put("requireSignedWaybill", current.get("requireSignedWaybill").asBoolean());
        body.put("defaultReturnDays", current.get("defaultReturnDays").asInt());
        body.put("expiryWarningDays", current.get("expiryWarningDays").asInt());
        body.put("version", current.at("/meta/version").isMissingNode() ? null : current.at("/meta/version").asLong());
        putJson("/settings/store", body, manager).andExpect(status().isOk());
    }

    @Test
    void managerModeAsksManagersThenTellsIssuersRequesterAndRecipient() throws Exception {
        UUID cups = item("CUP-N", "NON_RETURNABLE", pcs, 2.0);
        opening(cups, 20);
        JsonNode req = requisition(cups, 6);
        String reqId = req.at("/summary/id").asText();
        String no = req.at("/summary/number").asText();

        // the branch manager is asked; the store's reviewer is not (it cannot approve in this mode), nor are the issuers
        assertThat(of(manager, NotificationType.REQUISITION_AWAITING_APPROVAL)).hasSize(1);
        assertThat(of(manager, NotificationType.REQUISITION_AWAITING_APPROVAL).get(0).getActionUrl())
                .isEqualTo("/store/requisitions/" + reqId);
        assertThat(of(reviewer, NotificationType.REQUISITION_AWAITING_APPROVAL)).isEmpty();
        assertThat(of(issuer, NotificationType.REQUISITION_AWAITING_APPROVAL)).isEmpty();
        assertThat(ofType(NotificationType.REQUISITION_READY_TO_ISSUE)).isEmpty();
        // the requester is never told about their own request
        assertThat(userNotificationRepository.findAll()).noneMatch(n -> n.getRecipientUserId().equals(requester.getId()));

        approve(req);
        assertThat(of(requester, NotificationType.REQUISITION_APPROVED)).hasSize(1);
        UserNotificationEntity ready = of(issuer, NotificationType.REQUISITION_READY_TO_ISSUE).get(0);
        assertThat(ready.getTitle()).isEqualTo("Requisition Approved - Action Required");
        assertThat(ready.getMessage()).isEqualTo("Requisition " + no + " for the Kitchen department has been approved and is ready for processing.");
        assertThat(ready.getActionLabel()).isEqualTo("Process Requisition");
        assertThat(of(keeper, NotificationType.REQUISITION_READY_TO_ISSUE)).hasSize(1);
        // a storekeeper of another branch, and the approver himself, are not
        assertThat(of(keeperB, NotificationType.REQUISITION_READY_TO_ISSUE)).isEmpty();
        assertThat(of(manager, NotificationType.REQUISITION_READY_TO_ISSUE)).isEmpty();

        JsonNode wb = json(issue(req, "cups-n", issuer, 6).andExpect(status().isOk()));
        UserNotificationEntity sign = of(requester, NotificationType.WAYBILL_AWAITING_SIGNATURE).get(0);
        assertThat(sign.getTitle()).isEqualTo("Waybill Requires Your Signature");
        assertThat(sign.getActionUrl()).isEqualTo("/store/waybills/" + wb.get("id").asText());
        // the requester is the recipient, so one notification, not two
        assertThat(of(requester, NotificationType.ITEMS_READY_FOR_COLLECTION)).isEmpty();
    }

    @Test
    void storeModeAsksStoreApproversAndNoneModeOnlyAsksTheStoreToProcess() throws Exception {
        UUID pans = item("PAN-N", "NON_RETURNABLE", pcs, 4.0);
        opening(pans, 5);
        mode("STORE");
        JsonNode req = requisition(pans, 2);
        UserNotificationEntity review = of(reviewer, NotificationType.REQUISITION_AWAITING_APPROVAL).get(0);
        assertThat(review.getTitle()).isEqualTo("New Stock Requisition Awaiting Review");
        assertThat(review.getMessage()).contains("from the Kitchen department requires your review and approval");
        assertThat(of(issuer, NotificationType.REQUISITION_AWAITING_APPROVAL)).isEmpty();
        assertThat(req.at("/summary/approvalMode").asText()).isEqualTo("STORE");

        userNotificationRepository.deleteAll();
        mode("NONE");
        requisition(pans, 1);
        assertThat(ofType(NotificationType.REQUISITION_AWAITING_APPROVAL)).isEmpty();
        UserNotificationEntity process = of(issuer, NotificationType.REQUISITION_READY_TO_ISSUE).get(0);
        assertThat(process.getTitle()).isEqualTo("New Stock Requisition Received");
        assertThat(of(reviewer, NotificationType.REQUISITION_READY_TO_ISSUE)).isEmpty(); // reviewing is not issuing
    }

    @Test
    void rejectionTellsTheRequesterAndTheInboxIsPrivate() throws Exception {
        UUID mugs = item("MUG-N", "NON_RETURNABLE", pcs, 1.0);
        opening(mugs, 5);
        JsonNode req = requisition(mugs, 2);
        String reqId = req.at("/summary/id").asText();
        postJson("/store/requisitions/" + reqId + "/reject", Map.of("comment", "Use the old stock first"), manager).andExpect(status().isOk());

        UserNotificationEntity rejected = of(requester, NotificationType.REQUISITION_REJECTED).get(0);
        assertThat(rejected.getTitle()).isEqualTo("Stock Requisition Rejected");
        assertThat(rejected.getMessage()).endsWith("Please review the remarks.");

        JsonNode inbox = json(getJson("/notifications", requester).andExpect(status().isOk()));
        assertThat(inbox.get("total").asLong()).isEqualTo(1);
        getJson("/notifications/unread-count", requester).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.byModule.STORE").value(1));
        // somebody else's notification does not exist for them
        getJson("/notifications/" + rejected.getId(), issuer).andExpect(status().isNotFound());
        postJson("/notifications/" + rejected.getId() + "/read", Map.of(), issuer).andExpect(status().isNotFound());

        postJson("/notifications/" + rejected.getId() + "/read", Map.of(), requester).andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));
        getJson("/notifications/unread-count", requester).andExpect(jsonPath("$.total").value(0));
        postJson("/notifications/" + rejected.getId() + "/unread", Map.of(), requester).andExpect(status().isOk());
        postJson("/notifications/read-all", Map.of(), requester).andExpect(jsonPath("$.updated").value(1));
        getJson("/notifications?unread=true", requester).andExpect(jsonPath("$.total").value(0));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/notifications")).andExpect(status().isUnauthorized());
    }
}

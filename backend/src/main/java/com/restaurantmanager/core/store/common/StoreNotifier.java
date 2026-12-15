package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationRecipients;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreRepository;
import com.restaurantmanager.core.store.requisition.RequisitionEntity;
import com.restaurantmanager.core.store.waybill.WaybillEntity;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Store and requisition notifications through the central {@link NotificationCenter}. Recipients follow the same rules
 * the store enforces: endorsers of the requesting department, approvers allowed under the requisition's approval
 * mode, issuers who can work in the requisition's store, the waybill's designated recipient, the requester.
 */
@Component
public class StoreNotifier {
    private final NotificationCenter notifications;
    private final NotificationRecipients recipients;
    private final DepartmentRepository departments;
    private final StoreRepository stores;

    public StoreNotifier(NotificationCenter notifications, NotificationRecipients recipients, DepartmentRepository departments,
                         StoreRepository stores) {
        this.notifications = notifications;
        this.recipients = recipients;
        this.departments = departments;
        this.stores = stores;
    }

    private static String url(RequisitionEntity r) {
        return "/store/requisitions/" + r.getId();
    }

    private static String url(WaybillEntity w) {
        return "/store/waybills/" + w.getId();
    }

    private String department(UUID departmentId) {
        return departmentId == null ? "a department" : departments.findById(departmentId).map(d -> "the " + d.getName() + " department")
                .orElse("a department");
    }

    /** Submitted while department endorsement is required: the requesting department's endorsers. */
    public void awaitingEndorsement(RequisitionEntity r, UUID actor) {
        Set<UUID> to = recipients.storeWhere(a -> a.has(StorePermission.REQUISITION_ENDORSE) && a.canSeeBranch(r.getBranchId())
                && (Objects.equals(a.departmentId(), r.getDepartmentId()) || a.role() == Role.ADMIN));
        notifications.publish(Notice.of(NotificationType.REQUISITION_AWAITING_ENDORSEMENT, "requisition:" + r.getId() + ":awaiting-endorsement")
                .to(to).actor(actor)
                .title("Requisition Awaiting Endorsement")
                .message("Requisition " + r.getRequisitionNo() + " from " + department(r.getDepartmentId()) + " needs your endorsement.")
                .action(url(r)).related("StoreRequisition", r.getId()));
    }

    /**
     * Waiting for a decision. Manager/Admin approval: the branch's managers and administrators who may approve.
     * Store approval: the store's approvers. (No-approval requisitions go straight to {@link #readyToIssue}.)
     */
    public void awaitingApproval(RequisitionEntity r, boolean managerApproval, UUID actor) {
        Set<UUID> to = recipients.storeWhere(a -> a.has(StorePermission.REQUISITION_APPROVE) && a.canSeeBranch(r.getBranchId())
                && (!managerApproval || a.role() == Role.ADMIN || a.role() == Role.MANAGER));
        to.remove(r.getRequestedBy());
        notifications.publish(Notice.of(NotificationType.REQUISITION_AWAITING_APPROVAL, "requisition:" + r.getId() + ":awaiting-approval")
                .to(to).actor(actor)
                .title(managerApproval ? "Requisition Awaiting Manager Approval" : "New Stock Requisition Awaiting Review")
                .message(managerApproval
                        ? "Requisition " + r.getRequisitionNo() + " from " + department(r.getDepartmentId()) + " needs a manager's approval."
                        : "A new requisition (" + r.getRequisitionNo() + ") from " + department(r.getDepartmentId())
                        + " requires your review and approval.")
                .action(url(r)).related("StoreRequisition", r.getId()));
    }

    /** Approved (or needing no approval): the people who issue from the requisition's store. */
    public void readyToIssue(RequisitionEntity r, boolean afterApproval, UUID actor) {
        StoreEntity store = stores.findById(r.getStoreId()).orElse(null);
        if (store == null) return;
        Set<UUID> to = recipients.storeOperators(store, StorePermission.ISSUE);
        String dept = department(r.getDepartmentId());
        notifications.publish(Notice.of(NotificationType.REQUISITION_READY_TO_ISSUE, "requisition:" + r.getId() + ":ready-to-issue")
                .to(to).actor(actor)
                .title(afterApproval ? "Requisition Approved - Action Required" : "New Stock Requisition Received")
                .message(afterApproval
                        ? "Requisition " + r.getRequisitionNo() + " for " + dept + " has been approved and is ready for processing."
                        : "Requisition " + r.getRequisitionNo() + " from " + dept + " needs no further approval and is ready for processing.")
                .action(url(r)).related("StoreRequisition", r.getId()));
    }

    public void approved(RequisitionEntity r, UUID actor) {
        notifications.publish(Notice.of(NotificationType.REQUISITION_APPROVED, "requisition:" + r.getId() + ":approved")
                .to(r.getRequestedBy()).actor(actor)
                .title("Stock Requisition Approved")
                .message("Your stock requisition " + r.getRequisitionNo() + " has been approved. The store will prepare your items.")
                .action(url(r)).related("StoreRequisition", r.getId()));
    }

    public void rejected(RequisitionEntity r, UUID actor) {
        notifications.publish(Notice.of(NotificationType.REQUISITION_REJECTED, "requisition:" + r.getId() + ":rejected")
                .to(r.getRequestedBy()).actor(actor)
                .title("Stock Requisition Rejected")
                .message("Your stock requisition " + r.getRequisitionNo() + " has been rejected. Please review the remarks.")
                .action(url(r)).related("StoreRequisition", r.getId()));
    }

    /**
     * Items issued on a waybill: its recipient signs for and collects them; the requester (when someone else) hears that
     * the items are ready.
     */
    public void issued(RequisitionEntity r, WaybillEntity w, boolean signedCopyRequired, UUID actor) {
        String dept = department(r.getDepartmentId());
        notifications.publish(Notice.of(NotificationType.WAYBILL_AWAITING_SIGNATURE, "waybill:" + w.getId() + ":issued")
                .to(w.getRecipientUserId()).actor(actor)
                .title("Waybill Requires Your Signature")
                .message("Your requested items under " + r.getRequisitionNo() + " are ready for collection from the Store. Waybill "
                        + w.getWaybillNo() + " is awaiting your signature for items issued to " + dept
                        + (signedCopyRequired ? "; upload the signed copy once both parties have signed." : "."))
                .action(url(w)).related("StoreWaybill", w.getId()));
        if (!Objects.equals(r.getRequestedBy(), w.getRecipientUserId())) {
            notifications.publish(Notice.of(NotificationType.ITEMS_READY_FOR_COLLECTION, "waybill:" + w.getId() + ":ready")
                    .to(r.getRequestedBy()).actor(actor)
                    .title("Requested Items Ready")
                    .message("Your requested items under " + r.getRequisitionNo() + " are ready for collection from the Store ("
                            + w.getRecipientName() + " signs waybill " + w.getWaybillNo() + ").")
                    .action(url(w)).related("StoreWaybill", w.getId()));
        }
    }

    /** A signed copy waits to be checked: store officers of the waybill's store. */
    public void signedCopyUploaded(WaybillEntity w, UUID uploadedBy) {
        StoreEntity store = stores.findById(w.getStoreId()).orElse(null);
        if (store == null) return;
        Set<UUID> to = recipients.storeOperators(store, StorePermission.ISSUE);
        notifications.publish(Notice.of(NotificationType.WAYBILL_SIGNED_COPY_UPLOADED,
                        "waybill:" + w.getId() + ":signed-copy:" + w.getVersion())
                .to(to).actor(uploadedBy)
                .title("Signed Waybill Uploaded")
                .message("The signed copy of waybill " + w.getWaybillNo() + " (" + w.getRecipientName() + ") was uploaded and needs checking.")
                .action(url(w)).related("StoreWaybill", w.getId()));
    }

    /** The store refused the uploaded copy: its recipient uploads a new one. */
    public void signedCopyRejected(WaybillEntity w, String reason, UUID actor) {
        notifications.publish(Notice.of(NotificationType.WAYBILL_AWAITING_SIGNATURE, "waybill:" + w.getId() + ":copy-rejected:" + w.getVersion())
                .to(w.getRecipientUserId()).actor(actor)
                .title("Signed Waybill Not Accepted")
                .message("The signed copy of waybill " + w.getWaybillNo() + " was not accepted: " + reason + ". Please upload a new signed copy.")
                .action(url(w)).related("StoreWaybill", w.getId()));
    }

    /** A delivery recorded as a draft: the receiving officers of that store confirm it. */
    public void deliveryAwaitingConfirmation(com.restaurantmanager.core.store.receiving.GoodsReceiptEntity receipt, UUID actor) {
        StoreEntity store = stores.findById(receipt.getStoreId()).orElse(null);
        if (store == null) return;
        notifications.publish(Notice.of(NotificationType.DELIVERY_AWAITING_CONFIRMATION, "goods-receipt:" + receipt.getId() + ":draft")
                .to(recipients.storeOperators(store, StorePermission.STOCK_RECEIVE)).actor(actor)
                .title("Delivery Awaiting Confirmation")
                .message("Goods received note " + receipt.getReceiptNo() + " for " + store.getName()
                        + " was recorded and needs a receiving officer to confirm it.")
                .action("/store/receiving?focus=" + receipt.getId()).related("StoreGoodsReceipt", receipt.getId()));
    }

    /** A confirmed delivery came short, damaged or rejected: the people who deal with suppliers for that branch. */
    public void deliveryDiscrepancy(com.restaurantmanager.core.store.receiving.GoodsReceiptEntity receipt, java.util.List<String> discrepancies,
                                    UUID actor) {
        if (discrepancies.isEmpty()) return;
        String first = discrepancies.get(0) + (discrepancies.size() > 1 ? " and " + (discrepancies.size() - 1) + " more" : "");
        notifications.publish(Notice.of(NotificationType.DELIVERY_DISCREPANCY, "goods-receipt:" + receipt.getId() + ":discrepancy")
                .to(recipients.store(receipt.getBranchId(), StorePermission.SUPPLIER_MANAGE)).actor(actor)
                .title("Supplier Delivery Discrepancy")
                .message("Delivery " + receipt.getReceiptNo() + " was confirmed with discrepancies: " + first + ".")
                .action("/store/receiving?focus=" + receipt.getId()).related("StoreGoodsReceipt", receipt.getId()));
    }

    /**
     * Stock of a store item fell to its reorder level or ran out: the people who restock that store (receive deliveries
     * or manage items there). At most one notification a day per item, store and level.
     */
    public void stockLow(StoreEntity store, UUID itemId, String itemName, String sku, String available, String unit, boolean out) {
        Set<UUID> to = recipients.storeWhere(a -> a.canOperate(store)
                && (a.has(StorePermission.STOCK_RECEIVE) || a.has(StorePermission.ITEM_MANAGE)));
        notifications.publish(Notice.of(NotificationType.STORE_STOCK_LOW,
                        "store-stock:" + store.getId() + ":" + itemId + ":" + (out ? "out" : "low") + ":" + java.time.LocalDate.now())
                .to(to)
                .title(out ? "Store Item Out of Stock" : "Store Stock Running Low")
                .message(itemName + " (" + sku + ") in " + store.getName() + (out ? " has run out." : " is down to " + available + " " + unit + "."))
                .priority(out ? com.restaurantmanager.core.notification.center.NotificationPriority.URGENT : null)
                .action("/store/items?q=" + java.net.URLEncoder.encode(sku, java.nio.charset.StandardCharsets.UTF_8))
                .related("StoreItem", itemId)
                .expiresAt(java.time.Instant.now().plus(java.time.Duration.ofDays(14))));
    }

    /** Missing, lost or damaged stock reported: the people who may approve write-offs for that branch. */
    public void writeOffRequested(com.restaurantmanager.core.store.returns.WriteOffEntity w, String itemName, UUID actor) {
        notifications.publish(Notice.of(NotificationType.WRITE_OFF_AWAITING_APPROVAL, "write-off:" + w.getId() + ":requested")
                .to(recipients.store(w.getBranchId(), StorePermission.WRITE_OFF_APPROVE)).actor(actor)
                .title("Write-off Awaiting Approval")
                .message("Write-off " + w.getWriteOffNo() + " for " + itemName + " was reported and needs approval.")
                .action("/store/returns?tab=writeoffs&focus=" + w.getId()).related("StoreWriteOff", w.getId()));
    }

    public void completed(RequisitionEntity r, UUID actor) {
        notifications.publish(Notice.of(NotificationType.REQUISITION_COMPLETED, "requisition:" + r.getId() + ":completed")
                .to(r.getRequestedBy()).actor(actor)
                .title("Requisition Completed")
                .message("Requisition " + r.getRequisitionNo() + " is complete: every waybill is signed and filed.")
                .action(url(r)).related("StoreRequisition", r.getId()));
    }
}

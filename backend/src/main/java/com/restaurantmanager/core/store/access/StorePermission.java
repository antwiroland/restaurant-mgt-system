package com.restaurantmanager.core.store.access;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Granular Store permissions, stored by enum name in {@code store_user_permissions} and exposed by {@link #code()}.
 * Effective permissions are the role defaults ({@link StoreAccessService#defaultsFor}) plus per-user grants, so an admin
 * can make any staff account a storekeeper, store manager or auditor without new login roles.
 */
public enum StorePermission {
    VIEW("store.view", "Open the store module: dashboard, items and stock balances"),
    SETTINGS_MANAGE("store.settings.manage", "Manage stores, categories, units and store settings"),
    ITEM_MANAGE("store.item.manage", "Create and edit inventory items"),
    STOCK_OPENING("store.stock.opening", "Record opening stock balances"),
    STOCK_ADJUST("store.stock.adjust", "Record stock adjustments and wastage"),
    STOCK_RECEIVE("store.stock.receive", "Receive deliveries from suppliers (goods received notes)"),
    REQUISITION_CREATE("store.requisition.create", "Create and submit stock requisitions"),
    REQUISITION_VIEW_ALL("store.requisition.view_all", "See every requisition in your branches, not only your department's"),
    REQUISITION_ENDORSE("store.requisition.endorse", "Endorse department requisitions (department manager)"),
    REQUISITION_APPROVE("store.requisition.approve", "Approve or reject requisitions"),
    CLASSIFICATION_OVERRIDE("store.classification.override", "Override an item's returnable classification on a requisition"),
    ISSUE("store.issue", "Issue stock and generate waybills"),
    WAYBILL_REVERSE("store.waybill.reverse", "Reverse an unacknowledged waybill"),
    RETURN_PROCESS("store.return.process", "Receive returned items"),
    WRITE_OFF_REQUEST("store.writeoff.request", "Report missing, lost or damaged items"),
    WRITE_OFF_APPROVE("store.writeoff.approve", "Approve write-offs"),
    QUARANTINE_REVIEW("store.quarantine.review", "Release reviewed damaged stock back to available"),
    REPORTS_VIEW("store.reports.view", "View and export inventory reports"),
    AUDIT_VIEW("store.audit.view", "Read stock ledgers, approval histories and signatures"),
    BRANCH_ALL("store.branch.all", "Work with every branch's stores");

    private final String code;
    private final String description;

    StorePermission(String code, String description) {
        this.code = code;
        this.description = description;
    }

    public String code() {
        return code;
    }

    public String description() {
        return description;
    }

    public static Optional<StorePermission> fromCode(String value) {
        return Arrays.stream(values()).filter(p -> p.code.equals(value) || p.name().equals(value)).findFirst();
    }

    /** Branch managers run their branch's stores, but configuration and cross-branch reach stay with admins. */
    static final Set<StorePermission> MANAGER_DEFAULTS = EnumSet.complementOf(EnumSet.of(SETTINGS_MANAGE, BRANCH_ALL));

    /** Every other staff account may ask its store for supplies and follow its own requisitions and waybills. */
    static final Set<StorePermission> STAFF_DEFAULTS = EnumSet.of(REQUISITION_CREATE);

    /** Ready-made permission sets for the usual store jobs, applied to a staff account in one step. */
    public static Map<String, Set<StorePermission>> presets() {
        Map<String, Set<StorePermission>> presets = new LinkedHashMap<>();
        presets.put("Store Manager", EnumSet.of(VIEW, ITEM_MANAGE, STOCK_OPENING, STOCK_ADJUST, STOCK_RECEIVE, REQUISITION_CREATE,
                REQUISITION_VIEW_ALL, REQUISITION_APPROVE, CLASSIFICATION_OVERRIDE, WAYBILL_REVERSE, WRITE_OFF_REQUEST,
                WRITE_OFF_APPROVE, QUARANTINE_REVIEW, REPORTS_VIEW, AUDIT_VIEW));
        presets.put("Storekeeper", EnumSet.of(VIEW, STOCK_OPENING, STOCK_RECEIVE, REQUISITION_CREATE, REQUISITION_VIEW_ALL, ISSUE,
                RETURN_PROCESS, WRITE_OFF_REQUEST));
        presets.put("Purchasing Officer", EnumSet.of(VIEW, ITEM_MANAGE, STOCK_RECEIVE, REQUISITION_CREATE, REPORTS_VIEW));
        presets.put("Department Manager", EnumSet.of(VIEW, REQUISITION_CREATE, REQUISITION_ENDORSE, WRITE_OFF_REQUEST));
        presets.put("Department Staff", EnumSet.of(REQUISITION_CREATE));
        presets.put("Auditor", EnumSet.of(VIEW, REQUISITION_VIEW_ALL, REPORTS_VIEW, AUDIT_VIEW, BRANCH_ALL));
        return presets;
    }
}

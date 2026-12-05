package com.restaurantmanager.core.store.common;

/** Store documents with their own number series (REQ-2026-000001, WB-2026-000001...). */
public enum DocumentType {
    REQUISITION("REQ"), WAYBILL("WB"), RETURN("RET"), WRITE_OFF("WO"), ADJUSTMENT("ADJ"), GOODS_RECEIPT("GRN");

    private final String prefix;

    DocumentType(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}

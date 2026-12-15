package com.restaurantmanager.core.store.waybill;

/**
 * The paper trail of a waybill, separate from its digital acknowledgement.
 * AWAITING_SIGNED_COPY: the copy signed by both parties has not been uploaded.
 * SIGNED_COPY_UPLOADED: uploaded, waiting for the store to check it (it cannot be replaced unless the store rejects it).
 * COMPLETED: the store accepted the copy, or an authorised person completed it with a documented exception.
 * NOT_REQUIRED: issued while signed copies were not required (including every waybill issued before they existed).
 */
public enum WaybillDocumentStatus { NOT_REQUIRED, AWAITING_SIGNED_COPY, SIGNED_COPY_UPLOADED, COMPLETED }

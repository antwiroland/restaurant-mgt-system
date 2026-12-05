package com.restaurantmanager.core.store.common;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "store_document_sequences")
public class DocumentSequenceEntity {
    @Id
    @Column(name = "doc_type", length = 20)
    private String docType;

    @Column(name = "next_value", nullable = false)
    private long nextValue = 1;

    protected DocumentSequenceEntity() {
    }

    public DocumentSequenceEntity(String docType) {
        this.docType = docType;
    }

    public String getDocType() { return docType; }
    public long getNextValue() { return nextValue; }
    public void setNextValue(long nextValue) { this.nextValue = nextValue; }
}

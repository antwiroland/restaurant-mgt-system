package com.restaurantmanager.core.store.common;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Year;
import java.time.ZoneId;

/**
 * Hands out document numbers from a locked counter row per document type, inside the caller's transaction: a rolled
 * back document gives its number back, and two documents can never share one (the columns are also unique).
 */
@Service
public class DocumentNumberService implements ApplicationRunner {
    private final DocumentSequenceRepository repository;
    private final TransactionTemplate transactionTemplate;
    private final ZoneId zone;

    public DocumentNumberService(DocumentSequenceRepository repository, PlatformTransactionManager transactionManager,
                                 @org.springframework.beans.factory.annotation.Value("${app.timezone:Africa/Accra}") String timezone) {
        this.repository = repository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.zone = ZoneId.of(timezone);
    }

    /** Makes sure every counter row exists (the migration creates them; schema-less test databases do not). */
    @Override
    public void run(ApplicationArguments args) {
        transactionTemplate.executeWithoutResult(status -> {
            for (DocumentType type : DocumentType.values()) {
                if (!repository.existsById(type.name())) {
                    repository.save(new DocumentSequenceEntity(type.name()));
                }
            }
        });
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(DocumentType type) {
        DocumentSequenceEntity sequence = repository.lock(type.name())
                .orElseGet(() -> repository.saveAndFlush(new DocumentSequenceEntity(type.name())));
        long value = sequence.getNextValue();
        sequence.setNextValue(value + 1);
        repository.save(sequence);
        return String.format("%s-%d-%06d", type.prefix(), Year.now(zone).getValue(), value);
    }
}

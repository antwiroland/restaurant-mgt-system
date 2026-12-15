package com.restaurantmanager.core.store.document;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.hr.document.DocumentFileType;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.Kind;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.OwnerType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Files attached to store records (supplier invoices, delivery notes, signed waybill copies). The type is decided from
 * the file's own bytes, never from the name or the browser's content type; only PDF, PNG and JPEG are accepted. Files
 * live in a private directory and are only ever streamed back through the authorised endpoints of the record they
 * belong to. Callers check who may attach or read; this class keeps the bytes and the rows.
 */
@Service
public class StoreDocumentService {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final StoreDocumentRepository repository;
    private final StoreLookups lookups;
    private final Path root;

    public StoreDocumentService(StoreDocumentRepository repository, StoreLookups lookups,
                                @Value("${store.documents.dir:store-documents}") String dir) {
        this.repository = repository;
        this.lookups = lookups;
        this.root = Path.of(dir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot create store document directory " + root, ex);
        }
    }

    /** Checks and stores the file, then records it against its owner. The file is removed again if the transaction fails. */
    public StoreDocumentEntity attach(OwnerType ownerType, UUID ownerId, Kind kind, byte[] content, String originalName, UUID uploadedBy) {
        if (content == null || content.length == 0) {
            throw new ApiException(400, "The file is empty");
        }
        if (content.length > MAX_BYTES) {
            throw new ApiException(413, "Files must be 5 MB or smaller");
        }
        DocumentFileType type = DocumentFileType.detect(content, originalName)
                .filter(t -> t != DocumentFileType.DOCX)
                .orElseThrow(() -> new ApiException(400, "Only PDF, PNG or JPEG files can be uploaded"));
        String key = UUID.randomUUID().toString();
        try {
            Files.write(resolve(key), content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not store the file", ex);
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        deleteQuietly(key);
                    }
                }
            });
        }
        StoreDocumentEntity row = new StoreDocumentEntity();
        row.setOwnerType(ownerType);
        row.setOwnerId(ownerId);
        row.setKind(kind);
        row.setFileName(safeName(originalName, type));
        row.setContentType(type.contentType());
        row.setSizeBytes(content.length);
        row.setSha256(sha256(content));
        row.setStorageKey(key);
        row.setUploadedBy(uploadedBy);
        return repository.saveAndFlush(row);
    }

    public List<StoreDocumentEntity> of(OwnerType ownerType, UUID ownerId) {
        return repository.findByOwnerTypeAndOwnerIdOrderByUploadedAtAsc(ownerType, ownerId);
    }

    /** The document, provided it belongs to the given record (so one record's permission never opens another's files). */
    public StoreDocumentEntity owned(OwnerType ownerType, UUID ownerId, UUID documentId) {
        return repository.findById(documentId)
                .filter(d -> d.getOwnerType() == ownerType && Objects.equals(d.getOwnerId(), ownerId))
                .orElseThrow(() -> new ApiException(404, "Document not found"));
    }

    public void reject(StoreDocumentEntity document, UUID reviewer, String note) {
        document.setStatus(StoreDocumentEntity.Status.REJECTED);
        document.setReviewedBy(reviewer);
        document.setReviewedAt(Instant.now());
        document.setReviewNote(note);
        repository.saveAndFlush(document);
    }

    public void markReviewed(StoreDocumentEntity document, UUID reviewer, String note) {
        document.setReviewedBy(reviewer);
        document.setReviewedAt(Instant.now());
        document.setReviewNote(note);
        repository.saveAndFlush(document);
    }

    public Download read(StoreDocumentEntity document) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(resolve(document.getStorageKey()));
        } catch (IOException ex) {
            throw new ApiException(410, "The file is no longer available in storage");
        }
        return new Download(document.getFileName(), document.getContentType(), bytes);
    }

    public List<DocumentView> views(List<StoreDocumentEntity> documents) {
        Map<UUID, String> names = lookups.userNames(documents.stream()
                .flatMap(d -> java.util.stream.Stream.of(d.getUploadedBy(), d.getReviewedBy())).filter(Objects::nonNull).toList());
        return documents.stream().map(d -> new DocumentView(d.getId(), d.getKind().name(), d.getFileName(), d.getContentType(),
                d.getSizeBytes(), d.getSha256(), d.getStatus().name(), d.getUploadedBy(), names.get(d.getUploadedBy()), d.getUploadedAt(),
                d.getReviewedBy() == null ? null : names.get(d.getReviewedBy()), d.getReviewedAt(), d.getReviewNote())).toList();
    }

    private void deleteQuietly(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException | IllegalArgumentException ignored) {
            // best effort clean-up after a failed transaction
        }
    }

    private Path resolve(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid document key");
        }
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Invalid document key");
        }
        return path;
    }

    private static String safeName(String original, DocumentFileType type) {
        String base = original == null ? "" : Path.of(original.replace('\\', '/')).getFileName().toString();
        base = base.replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (base.isEmpty() || base.equals(".") || base.equals("..")) base = "document";
        if (base.length() > 150) base = base.substring(0, 150);
        String ext = "." + type.extension();
        return base.toLowerCase().endsWith(ext) ? base : base + ext;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Download(String fileName, String contentType, byte[] content) {}

    public record DocumentView(UUID id, String kind, String fileName, String contentType, long sizeBytes, String sha256, String status,
                               UUID uploadedById, String uploadedByName, Instant uploadedAt, String reviewedByName, Instant reviewedAt,
                               String reviewNote) {}
}

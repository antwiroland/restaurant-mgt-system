package com.restaurantmanager.core.hr.payroll.disbursement;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.crypto.DataEncryptor;
import com.restaurantmanager.core.hr.access.HrAccessService;
import com.restaurantmanager.core.hr.access.HrAccessService.HrAccess;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.hr.common.HrAuditService;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.hr.payroll.PaymentMethod;
import com.restaurantmanager.core.hr.payroll.PayrollRunEntity;
import com.restaurantmanager.core.hr.payroll.PayrollRunRepository;
import com.restaurantmanager.core.hr.payroll.PayrollRunStatus;
import com.restaurantmanager.core.hr.payroll.PayslipEntity;
import com.restaurantmanager.core.hr.payroll.PayslipRepository;
import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.payment.TransferEventHandler;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pays finalized payroll through a payout provider.
 *
 * <p>Workflow: someone with {@code hr.payroll.pay} builds a batch from a finalized run's unpaid payslips (DRAFT) and
 * submits it (PENDING_APPROVAL). Someone else with {@code hr.payroll.approve} approves it after re-typing the total
 * (APPROVED): this is the explicit authorization for the money transfer. {@code hr.payroll.pay} then sends it
 * (PROCESSING); each payment ends SUCCESSFUL, FAILED or REVERSED, and the batch ends SUCCESSFUL or FAILED (needs
 * attention). Payslips are marked paid only when the provider reports the transfer as successful.
 *
 * <p>Money safety:
 * <ul>
 *   <li>Each payment attempt has its own reference; the provider rejects a second transfer with the same reference.</li>
 *   <li>Before a transfer is requested, the payment is saved as PROCESSING with {@code statusUnknown}. If the call
 *   times out or the provider errors, it stays that way and is never re-sent until its real status is checked
 *   (manual "check" or retry, the reconciliation job, or the provider's callback).</li>
 *   <li>A retry first checks the current attempt with the provider; a new attempt (new reference) is only made when
 *   the provider says the old one failed or does not exist.</li>
 *   <li>The destination is snapshotted (encrypted) when the batch is built and fingerprinted; if the employee's payout
 *   details change afterwards, the payment is stopped instead of sending money somewhere unapproved.</li>
 *   <li>A payment the provider later reverses un-marks the payslip, and the run goes back to finalized.</li>
 * </ul>
 */
@Service
public class DisbursementService implements TransferEventHandler {
    private static final Logger log = LoggerFactory.getLogger(DisbursementService.class);
    private static final Set<PayoutItemStatus> LOCKS_PAYSLIP = EnumSet.of(PayoutItemStatus.QUEUED, PayoutItemStatus.PROCESSING,
            PayoutItemStatus.FAILED, PayoutItemStatus.REVERSED);
    private static final Set<PayoutBatchStatus> NOT_STARTED = EnumSet.of(PayoutBatchStatus.DRAFT, PayoutBatchStatus.PENDING_APPROVAL, PayoutBatchStatus.APPROVED);

    private final PayoutBatchRepository batchRepository;
    private final PayoutItemRepository itemRepository;
    private final PayoutEventRepository eventRepository;
    private final PayrollRunRepository runRepository;
    private final PayslipRepository payslipRepository;
    private final EmployeeRepository employeeRepository;
    private final BranchRepository branchRepository;
    private final UserRepository userRepository;
    private final HrAccessService accessService;
    private final HrAuditService audit;
    private final NotificationCenter notifications;
    private final PayoutProvider provider;
    private final DataEncryptor encryptor;
    private final TransactionTemplate newTx;
    private final ZoneId zone;
    private final com.restaurantmanager.core.settings.SettingsService settings;

    public DisbursementService(PayoutBatchRepository batchRepository, PayoutItemRepository itemRepository, PayoutEventRepository eventRepository,
                               PayrollRunRepository runRepository, PayslipRepository payslipRepository, EmployeeRepository employeeRepository,
                               BranchRepository branchRepository, UserRepository userRepository, HrAccessService accessService,
                               HrAuditService audit, NotificationCenter notifications, PayoutProvider provider, DataEncryptor encryptor,
                               PlatformTransactionManager transactionManager,
                               @Value("${app.timezone:Africa/Accra}") String timeZone,
                               com.restaurantmanager.core.settings.SettingsService settings) {
        this.batchRepository = batchRepository;
        this.itemRepository = itemRepository;
        this.eventRepository = eventRepository;
        this.runRepository = runRepository;
        this.payslipRepository = payslipRepository;
        this.employeeRepository = employeeRepository;
        this.branchRepository = branchRepository;
        this.userRepository = userRepository;
        this.accessService = accessService;
        this.audit = audit;
        this.notifications = notifications;
        this.provider = provider;
        this.encryptor = encryptor;
        this.newTx = new TransactionTemplate(transactionManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.zone = ZoneId.of(timeZone);
        this.settings = settings;
    }

    // ================================================================ provider

    public ProviderInfo providerInfo(UserPrincipal principal) {
        accessService.requireAny(principal, HrPermission.PAYROLL_PAY, HrPermission.PAYROLL_APPROVE, HrPermission.PAYROLL_VIEW);
        return new ProviderInfo(provider.name(), provider.configured(), provider.unavailableReason());
    }

    /** Banks and Mobile Money networks the provider can pay (empty when no provider is configured). */
    public List<PayoutProvider.Bank> banks(UserPrincipal principal, String currency) {
        accessService.access(principal);
        if (!provider.configured()) return List.of();
        try {
            return provider.banks(currency == null || currency.isBlank() ? "GHS" : currency);
        } catch (PayoutProvider.Rejected | PayoutProvider.Unavailable e) {
            throw new ApiException(502, "Could not load the bank list from the payout provider");
        }
    }

    // ================================================================ batches: build and approve

    @Transactional
    public CreateResult create(UserPrincipal principal, CreateRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_PAY);
        PayrollRunEntity run = runRepository.findById(request.runId()).orElseThrow(() -> new ApiException(404, "Payroll run not found"));
        if (!access.canSeeBranch(run.getBranchId())) throw new ApiException(404, "Payroll run not found");
        if (run.getStatus() != PayrollRunStatus.FINALIZED) {
            throw new ApiException(409, "Only finalized runs with unpaid payslips can be paid out");
        }
        List<PayslipEntity> slips = payslipRepository.findByRunId(run.getId());
        Set<UUID> chosen = request.payslipIds() == null || request.payslipIds().isEmpty() ? null : Set.copyOf(request.payslipIds());
        if (chosen != null && !slips.stream().map(PayslipEntity::getId).collect(Collectors.toSet()).containsAll(chosen)) {
            throw new ApiException(400, "Some payslips are not part of this run");
        }
        Set<UUID> locked = lockedPayslips(slips.stream().map(PayslipEntity::getId).toList());
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(slips.stream().map(PayslipEntity::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));

        PayoutBatchEntity batch = new PayoutBatchEntity();
        batch.setBatchNumber(nextNumber());
        batch.setRunId(run.getId());
        batch.setBranchId(run.getBranchId());
        batch.setProvider(provider.name());
        batch.setCurrency(run.getCurrency());
        batch.setCreatedBy(access.userId());
        batch = batchRepository.save(batch);

        List<Excluded> excluded = new ArrayList<>();
        List<PayoutItemEntity> items = new ArrayList<>();
        for (PayslipEntity slip : slips) {
            if (chosen != null && !chosen.contains(slip.getId())) continue;
            EmployeeEntity e = employees.get(slip.getEmployeeId());
            String name = e == null ? "Unknown" : e.fullName();
            if (slip.getPaidAt() != null) { if (chosen != null) excluded.add(new Excluded(slip.getEmployeeId(), name, "Already paid")); continue; }
            if (slip.getNet() == null || slip.getNet().signum() <= 0) { excluded.add(new Excluded(slip.getEmployeeId(), name, "Nothing to pay")); continue; }
            if (locked.contains(slip.getId())) { excluded.add(new Excluded(slip.getEmployeeId(), name, "Already in another payout batch")); continue; }
            Destination d = e == null ? null : destination(e);
            if (d == null || d.problem() != null) {
                excluded.add(new Excluded(slip.getEmployeeId(), name, d == null ? "Employee not found" : d.problem()));
                continue;
            }
            PayoutItemEntity item = new PayoutItemEntity();
            item.assignId();
            item.setBatchId(batch.getId());
            item.setPayslipId(slip.getId());
            item.setEmployeeId(e.getId());
            item.setAmount(slip.getNet());
            item.setMethod(d.method());
            item.setAccountName(d.accountName());
            item.setAccountNumber(d.accountNumber());
            item.setDestinationCode(d.code());
            item.setDestinationLabel(d.label());
            item.setDestinationFingerprint(d.fingerprint());
            item.setStatus(PayoutItemStatus.QUEUED);
            item.setReference(reference(item.getId(), 1));
            items.add(item);
        }
        if (items.isEmpty()) {
            throw new ApiException(409, "Nobody in this run can be paid through the provider"
                    + (excluded.isEmpty() ? "" : ": " + excluded.stream().map(x -> x.employeeName() + " (" + x.reason() + ")").collect(Collectors.joining("; "))));
        }
        itemRepository.saveAll(items);
        recount(batch, items);
        batchRepository.save(batch);
        log(access.userId(), batch, "CREATED", Map.of("payments", items.size(), "excluded", excluded.size()));
        return new CreateResult(detail(batch), excluded);
    }

    @Transactional
    public BatchDetail removeItem(UserPrincipal principal, UUID batchId, UUID itemId) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_PAY);
        PayoutBatchEntity batch = batch(access, batchId);
        if (batch.getStatus() != PayoutBatchStatus.DRAFT) throw new ApiException(409, "Payments can only be removed from a draft batch");
        PayoutItemEntity item = itemRepository.findById(itemId).filter(i -> i.getBatchId().equals(batchId))
                .orElseThrow(() -> new ApiException(404, "Payment not found"));
        itemRepository.delete(item);
        itemRepository.flush();
        List<PayoutItemEntity> rest = itemRepository.findByBatchIdOrderByCreatedAtAsc(batchId);
        if (rest.isEmpty()) {
            throw new ApiException(409, "A batch needs at least one payment; cancel the batch instead");
        }
        recount(batch, rest);
        batchRepository.save(batch);
        log(access.userId(), batch, "PAYMENT_REMOVED", Map.of("payments", rest.size()));
        return detail(batch);
    }

    @Transactional
    public BatchDetail submit(UserPrincipal principal, UUID batchId) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_PAY);
        PayoutBatchEntity batch = batch(access, batchId);
        if (batch.getStatus() != PayoutBatchStatus.DRAFT) throw new ApiException(409, "Only a draft batch can be submitted");
        batch.setStatus(PayoutBatchStatus.PENDING_APPROVAL);
        batch.setSubmittedBy(access.userId());
        batch.setSubmittedAt(Instant.now());
        batch.setDecisionNote(null);
        batchRepository.save(batch);
        log(access.userId(), batch, "SUBMITTED", null);
        return detail(batch);
    }

    /**
     * Explicit authorization of the transfers: a different person from whoever built or submitted the batch, not paid in
     * it, re-types the total. Destinations are checked again against the employees' current details.
     */
    @Transactional
    public BatchDetail approve(UserPrincipal principal, UUID batchId, ApproveRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_APPROVE);
        PayoutBatchEntity batch = batch(access, batchId);
        if (batch.getStatus() != PayoutBatchStatus.PENDING_APPROVAL) throw new ApiException(409, "Only a batch waiting for approval can be approved");
        if (access.userId().equals(batch.getCreatedBy()) || access.userId().equals(batch.getSubmittedBy())) {
            throw new ApiException(403, "Someone other than the person who prepared this batch must approve it");
        }
        List<PayoutItemEntity> items = itemRepository.findByBatchIdOrderByCreatedAtAsc(batchId);
        Optional<EmployeeEntity> me = employeeRepository.findByUserId(access.userId());
        if (me.isPresent() && items.stream().anyMatch(i -> i.getEmployeeId().equals(me.get().getId()))) {
            throw new ApiException(403, "You are paid in this batch; someone else must approve it");
        }
        if (request.confirmTotal() == null || request.confirmTotal().compareTo(batch.getTotalAmount()) != 0) {
            throw new ApiException(400, "The total you typed does not match the batch total");
        }
        List<String> changed = changedDestinations(items);
        if (!changed.isEmpty()) {
            throw new ApiException(409, "Payout details changed since the batch was built for: " + String.join(", ", changed)
                    + ". Cancel this batch and build a new one.");
        }
        batch.setStatus(PayoutBatchStatus.APPROVED);
        batch.setApprovedBy(access.userId());
        batch.setApprovedAt(Instant.now());
        batch.setDecisionNote(blankToNull(request.note()));
        batchRepository.save(batch);
        log(access.userId(), batch, "APPROVED", Map.of("payments", items.size()));
        return detail(batch);
    }

    @Transactional
    public BatchDetail reject(UserPrincipal principal, UUID batchId, NoteRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_APPROVE);
        PayoutBatchEntity batch = batch(access, batchId);
        if (batch.getStatus() != PayoutBatchStatus.PENDING_APPROVAL) throw new ApiException(409, "Only a batch waiting for approval can be sent back");
        batch.setStatus(PayoutBatchStatus.DRAFT);
        batch.setDecisionNote(blankToNull(request.note()));
        batchRepository.save(batch);
        log(access.userId(), batch, "SENT_BACK", null);
        return detail(batch);
    }

    @Transactional
    public BatchDetail cancel(UserPrincipal principal, UUID batchId, NoteRequest request) {
        HrAccess access = accessService.requireAny(principal, HrPermission.PAYROLL_PAY, HrPermission.PAYROLL_APPROVE);
        PayoutBatchEntity batch = batch(access, batchId);
        if (!NOT_STARTED.contains(batch.getStatus())) throw new ApiException(409, "A batch that has started sending cannot be cancelled");
        if (request.note() == null || request.note().isBlank()) throw new ApiException(400, "Give a reason");
        for (PayoutItemEntity item : itemRepository.findByBatchIdOrderByCreatedAtAsc(batchId)) {
            item.setStatus(PayoutItemStatus.CANCELLED);
            itemRepository.save(item);
        }
        batch.setStatus(PayoutBatchStatus.CANCELLED);
        batch.setCancelledBy(access.userId());
        batch.setCancelledAt(Instant.now());
        batch.setCancelReason(request.note().trim());
        batchRepository.save(batch);
        log(access.userId(), batch, "CANCELLED", null);
        return detail(batch);
    }

    // ================================================================ sending

    /** Sends every queued payment of an approved batch. Each payment is committed on its own. */
    public BatchDetail send(UserPrincipal principal, UUID batchId) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_PAY);
        if (!provider.configured()) throw new ApiException(503, provider.unavailableReason());
        List<UUID> queued = newTx.execute(status -> {
            PayoutBatchEntity batch = batchRepository.lockById(batchId).orElseThrow(() -> new ApiException(404, "Payout batch not found"));
            if (!access.canSeeBranch(batch.getBranchId())) throw new ApiException(404, "Payout batch not found");
            if (batch.getStatus() != PayoutBatchStatus.APPROVED) throw new ApiException(409, "Only an approved batch can be sent");
            if (!provider.name().equals(batch.getProvider()) && !"none".equals(batch.getProvider())) {
                throw new ApiException(409, "This batch was prepared for " + batch.getProvider() + ", but payouts now use " + provider.name());
            }
            batch.setProvider(provider.name());
            batch.setStatus(PayoutBatchStatus.PROCESSING);
            batch.setStartedBy(access.userId());
            batch.setStartedAt(Instant.now());
            batchRepository.save(batch);
            log(access.userId(), batch, "SENDING", null);
            return itemRepository.findByBatchIdOrderByCreatedAtAsc(batchId).stream()
                    .filter(i -> i.getStatus() == PayoutItemStatus.QUEUED).map(PayoutItemEntity::getId).toList();
        });
        for (UUID itemId : Objects.requireNonNull(queued)) {
            dispatch(itemId, access.userId());
        }
        return newTx.execute(status -> {
            PayoutBatchEntity batch = batchRepository.findById(batchId).orElseThrow();
            refreshBatch(batch);
            return detail(batch);
        });
    }

    /**
     * Sends one queued payment: checks the destination, registers the recipient, marks the payment as in flight with an
     * unknown outcome (committed), asks the provider, then records what the provider said.
     */
    private void dispatch(UUID itemId, UUID actorId) {
        PayoutItemEntity ready = newTx.execute(status -> {
            PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow();
            if (item.getStatus() != PayoutItemStatus.QUEUED) return null;
            PayslipEntity slip = payslipRepository.findById(item.getPayslipId()).orElseThrow();
            if (slip.getPaidAt() != null) {
                item.setStatus(PayoutItemStatus.CANCELLED);
                item.setFailureReason("The payslip was already marked paid");
                eventRepository.save(PayoutEventEntity.of(item, PayoutEventAction.MANUAL, "CANCELLED", null, item.getFailureReason(), actorId));
                return null;
            }
            EmployeeEntity e = employeeRepository.findById(item.getEmployeeId()).orElseThrow();
            Destination now = destination(e);
            if (now.problem() != null || !now.fingerprint().equals(item.getDestinationFingerprint())) {
                item.setStatus(PayoutItemStatus.FAILED);
                item.setFailureReason("Payout details changed after approval; nothing was sent. Check them, then retry.");
                eventRepository.save(PayoutEventEntity.of(item, PayoutEventAction.MANUAL, "BLOCKED", null, item.getFailureReason(), actorId));
                return null;
            }
            return item;
        });
        if (ready == null) return;

        String recipient = ready.getRecipientCode();
        if (recipient == null) {
            try {
                recipient = provider.createRecipient(new PayoutProvider.Recipient(ready.getMethod() == PaymentMethod.MOBILE_MONEY,
                        ready.getAccountName(), ready.getAccountNumber(), ready.getDestinationCode(), currencyOf(ready)));
                String code = recipient;
                newTx.executeWithoutResult(s -> {
                    PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow();
                    item.setRecipientCode(code);
                    eventRepository.save(PayoutEventEntity.of(item, PayoutEventAction.RECIPIENT, "OK", null, null, actorId));
                });
            } catch (PayoutProvider.Rejected ex) {
                // No transfer was requested: a definite failure.
                finish(itemId, PayoutEventAction.RECIPIENT, null, ex.getMessage(), actorId, true);
                return;
            } catch (PayoutProvider.Unavailable ex) {
                // Still nothing sent: leave it queued for the next send/retry.
                newTx.executeWithoutResult(s -> {
                    PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow();
                    item.setFailureReason("Could not register the recipient: " + ex.getMessage() + ". Nothing was sent; retry.");
                    item.setStatus(PayoutItemStatus.FAILED);
                    eventRepository.save(PayoutEventEntity.of(item, PayoutEventAction.RECIPIENT, "UNAVAILABLE", null, ex.getMessage(), actorId));
                });
                return;
            }
        }

        // Committed before the call: if we never hear back, the payment is known to be possibly in flight.
        PayoutItemEntity inFlight = newTx.execute(s -> {
            PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow();
            item.setStatus(PayoutItemStatus.PROCESSING);
            item.setStatusUnknown(true);
            item.setFailureReason(null);
            item.setSentAt(Instant.now());
            return itemRepository.save(item);
        });
        PayoutProvider.TransferResult result;
        try {
            result = provider.sendTransfer(inFlight.getReference(), inFlight.getAmount(), currencyOf(inFlight), recipient,
                    "Salary " + inFlight.getReference());
        } catch (PayoutProvider.Rejected ex) {
            String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase(Locale.ROOT);
            if (msg.contains("duplicate") || msg.contains("reference")) {
                // A transfer with this reference may already exist: keep it unknown and check, never resend.
                markUnknown(itemId, PayoutEventAction.SEND, ex.getMessage(), actorId);
            } else {
                finish(itemId, PayoutEventAction.SEND, null, ex.getMessage(), actorId, true);
            }
            return;
        } catch (PayoutProvider.Unavailable ex) {
            markUnknown(itemId, PayoutEventAction.SEND, ex.getMessage(), actorId);
            return;
        }
        apply(itemId, result, PayoutEventAction.SEND, actorId, null);
    }

    private void markUnknown(UUID itemId, PayoutEventAction action, String message, UUID actorId) {
        newTx.executeWithoutResult(s -> {
            PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow();
            item.setStatusUnknown(true);
            item.setFailureReason("Outcome not known yet (" + message + "). The status will be checked before anything is resent.");
            eventRepository.save(PayoutEventEntity.of(item, action, "UNKNOWN", null, message, actorId));
        });
    }

    /** A definite failure: nothing was transferred. */
    private void finish(UUID itemId, PayoutEventAction action, String providerStatus, String message, UUID actorId, boolean failed) {
        newTx.executeWithoutResult(s -> {
            PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow();
            item.setStatus(failed ? PayoutItemStatus.FAILED : item.getStatus());
            item.setStatusUnknown(false);
            item.setProviderStatus(providerStatus);
            item.setFailureReason(message);
            eventRepository.save(PayoutEventEntity.of(item, action, "FAILED", providerStatus, message, actorId));
            refreshBatch(batchRepository.findById(item.getBatchId()).orElseThrow());
        });
    }

    /** Records a provider answer (send, verify or callback) and its consequences. */
    private void apply(UUID itemId, PayoutProvider.TransferResult r, PayoutEventAction action, UUID actorId, String providerEventId) {
        newTx.executeWithoutResult(s -> applyInTransaction(itemRepository.lockById(itemId).orElseThrow(), r, action, actorId, providerEventId));
    }

    private void applyInTransaction(PayoutItemEntity item, PayoutProvider.TransferResult r, PayoutEventAction action, UUID actorId, String providerEventId) {
        PayoutEventEntity event = PayoutEventEntity.of(item, action, r.state().name(), r.providerStatus(), r.message(), actorId);
        event.setProviderEventId(providerEventId);
        eventRepository.save(event);
        item.setLastCheckedAt(Instant.now());
        item.setProviderStatus(r.providerStatus());
        if (r.transferCode() != null) item.setProviderTransferCode(r.transferCode());
        PayoutItemStatus before = item.getStatus();
        switch (r.state()) {
            case PROCESSING -> {
                if (before == PayoutItemStatus.PROCESSING) {
                    item.setStatusUnknown(false);
                    item.setFailureReason(r.message() != null && r.providerStatus().equals("otp") ? r.message() : null);
                }
            }
            case SUCCESSFUL -> {
                if (before != PayoutItemStatus.SUCCESSFUL) {
                    item.setStatus(PayoutItemStatus.SUCCESSFUL);
                    item.setStatusUnknown(false);
                    item.setFailureReason(null);
                    item.setCompletedAt(Instant.now());
                    markPaid(item);
                }
            }
            case FAILED -> {
                if (before == PayoutItemStatus.SUCCESSFUL) {
                    reverse(item, r.message());
                } else if (before == PayoutItemStatus.PROCESSING || before == PayoutItemStatus.QUEUED) {
                    item.setStatus(PayoutItemStatus.FAILED);
                    item.setStatusUnknown(false);
                    item.setFailureReason(r.message() == null || r.message().isBlank() ? "The provider reported the transfer as failed" : r.message());
                    item.setCompletedAt(Instant.now());
                }
            }
            case REVERSED -> {
                if (before == PayoutItemStatus.SUCCESSFUL) {
                    reverse(item, r.message());
                } else if (before == PayoutItemStatus.PROCESSING) {
                    item.setStatus(PayoutItemStatus.REVERSED);
                    item.setStatusUnknown(false);
                    item.setFailureReason("The transfer was reversed");
                    item.setCompletedAt(Instant.now());
                }
            }
        }
        itemRepository.save(item);
        if (before != item.getStatus()) {
            audit.log(actorId, AuditAction.HR_PAYOUT_PAYMENT_CHANGED, "PayoutItem", item.getId(),
                    Map.of("from", before.name(), "to", item.getStatus().name(), "via", action.name(), "reference", item.getReference()));
        }
        refreshBatch(batchRepository.findById(item.getBatchId()).orElseThrow());
    }

    private void markPaid(PayoutItemEntity item) {
        PayoutBatchEntity batch = batchRepository.findById(item.getBatchId()).orElseThrow();
        PayslipEntity slip = payslipRepository.findById(item.getPayslipId()).orElseThrow();
        if (slip.getPaidAt() == null) {
            slip.setPaymentMethod(item.getMethod());
            slip.setPaymentReference(item.getReference());
            slip.setPaidAt(Instant.now());
            slip.setPaidBy(batch.getStartedBy());
            payslipRepository.save(slip);
        }
        PayrollRunEntity run = runRepository.findById(slip.getRunId()).orElseThrow();
        if (run.getStatus() == PayrollRunStatus.FINALIZED
                && payslipRepository.findByRunId(run.getId()).stream().allMatch(p -> p.getPaidAt() != null)) {
            run.setStatus(PayrollRunStatus.PAID);
            runRepository.save(run);
        }
        // No amount or account details in the message: the payslip page shows them to its owner only.
        employeeRepository.findById(item.getEmployeeId()).map(EmployeeEntity::getUserId).ifPresent(userId ->
                notifications.publish(Notice.of(NotificationType.SALARY_PAID, "payout-item:" + item.getId() + ":paid")
                        .to(userId)
                        .title("Salary Paid")
                        .message("Your pay for " + com.restaurantmanager.core.hr.payroll.PayrollService.periodName(run.getPeriodStart(), run.getPeriodEnd())
                                + " has been sent to your payout account.")
                        .action("/hr/my-payslips?focus=" + slip.getId())
                        .related("Payslip", slip.getId())));
    }

    /** The provider took back a successful transfer: the payslip is unpaid again. */
    private void reverse(PayoutItemEntity item, String message) {
        item.setStatus(PayoutItemStatus.REVERSED);
        item.setStatusUnknown(false);
        item.setFailureReason(message == null || message.isBlank() ? "The provider reversed this transfer" : message);
        PayslipEntity slip = payslipRepository.findById(item.getPayslipId()).orElseThrow();
        if (item.getReference().equals(slip.getPaymentReference())) {
            slip.setPaidAt(null);
            slip.setPaidBy(null);
            slip.setPaymentMethod(null);
            slip.setPaymentReference(null);
            payslipRepository.save(slip);
            PayrollRunEntity run = runRepository.findById(slip.getRunId()).orElseThrow();
            if (run.getStatus() == PayrollRunStatus.PAID) {
                run.setStatus(PayrollRunStatus.FINALIZED);
                runRepository.save(run);
            }
        }
    }

    // ================================================================ checking, retrying, callbacks

    /** Asks the provider for the payment's real status. */
    public ItemView check(UserPrincipal principal, UUID itemId) {
        HrAccess access = accessService.requireAny(principal, HrPermission.PAYROLL_PAY, HrPermission.PAYROLL_APPROVE);
        PayoutItemEntity item = item(access, itemId);
        if (item.getStatus() == PayoutItemStatus.QUEUED || item.getStatus() == PayoutItemStatus.CANCELLED) {
            throw new ApiException(409, "This payment has not been sent");
        }
        verify(item, access.userId());
        return newTx.execute(s -> itemView(itemRepository.findById(itemId).orElseThrow(), true));
    }

    /**
     * Retries a failed, reversed or unknown payment. The current attempt is always checked with the provider first;
     * money is only sent again when the provider confirms the previous attempt failed or never existed.
     */
    public ItemView retry(UserPrincipal principal, UUID itemId) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_PAY);
        if (!provider.configured()) throw new ApiException(503, provider.unavailableReason());
        PayoutItemEntity item = item(access, itemId);
        PayoutBatchEntity batch = batchRepository.findById(item.getBatchId()).orElseThrow();
        if (NOT_STARTED.contains(batch.getStatus()) || batch.getStatus() == PayoutBatchStatus.CANCELLED) {
            throw new ApiException(409, "This batch has not been sent");
        }
        boolean unknown = item.getStatus() == PayoutItemStatus.PROCESSING && item.isStatusUnknown();
        if (item.getStatus() != PayoutItemStatus.FAILED && item.getStatus() != PayoutItemStatus.REVERSED && !unknown) {
            throw new ApiException(409, "Only failed, reversed or unconfirmed payments can be retried");
        }
        Optional<PayoutProvider.TransferResult> current;
        if (item.getSentAt() == null) {
            current = Optional.empty(); // never reached the transfer step (recipient or destination problem)
        } else {
            try {
                current = provider.verifyTransfer(item.getReference());
            } catch (PayoutProvider.Unavailable e) {
                throw new ApiException(503, "Could not check this payment with the provider, so it was not resent. Try again later.");
            }
        }
        if (current.isPresent()) {
            PayoutProvider.TransferResult r = current.get();
            apply(itemId, r, PayoutEventAction.VERIFY, access.userId(), null);
            if (r.state() == PayoutProvider.State.SUCCESSFUL || r.state() == PayoutProvider.State.PROCESSING) {
                // The money went (or is going): do not send it again.
                return newTx.execute(s -> itemView(itemRepository.findById(itemId).orElseThrow(), true));
            }
        }
        boolean sameReference = current.isEmpty();
        newTx.executeWithoutResult(s -> {
            PayoutItemEntity locked = itemRepository.lockById(itemId).orElseThrow();
            if (!sameReference) {
                // The provider has a failed/reversed transfer under the old reference: a new attempt needs a new one.
                locked.setAttempt(locked.getAttempt() + 1);
                locked.setReference(reference(locked.getId(), locked.getAttempt()));
            }
            locked.setStatus(PayoutItemStatus.QUEUED);
            locked.setStatusUnknown(false);
            locked.setFailureReason(null);
            locked.setCompletedAt(null);
            itemRepository.save(locked);
            eventRepository.save(PayoutEventEntity.of(locked, PayoutEventAction.MANUAL, "RETRY", null,
                    sameReference ? "Provider has no transfer with this reference; sending it" : "New attempt " + locked.getAttempt(), access.userId()));
            PayoutBatchEntity b = batchRepository.findById(locked.getBatchId()).orElseThrow();
            b.setStatus(PayoutBatchStatus.PROCESSING);
            b.setCompletedAt(null);
            batchRepository.save(b);
            audit.log(access.userId(), AuditAction.HR_PAYOUT_PAYMENT_CHANGED, "PayoutItem", itemId, Map.of("operation", "RETRY", "reference", locked.getReference()));
        });
        dispatch(itemId, access.userId());
        return newTx.execute(s -> {
            refreshBatch(batchRepository.findById(item.getBatchId()).orElseThrow());
            return itemView(itemRepository.findById(itemId).orElseThrow(), true);
        });
    }

    /** Takes a failed or reversed payment out of the batch so the payslip can be paid another way. */
    @Transactional
    public ItemView cancelItem(UserPrincipal principal, UUID itemId, NoteRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PAYROLL_PAY);
        PayoutItemEntity item = itemRepository.lockById(itemId).orElseThrow(() -> new ApiException(404, "Payment not found"));
        PayoutBatchEntity batch = batchRepository.findById(item.getBatchId()).orElseThrow();
        if (!access.canSeeBranch(batch.getBranchId())) throw new ApiException(404, "Payment not found");
        if (item.getStatus() != PayoutItemStatus.FAILED && item.getStatus() != PayoutItemStatus.REVERSED) {
            throw new ApiException(409, "Only failed or reversed payments can be taken out");
        }
        if (request.note() == null || request.note().isBlank()) throw new ApiException(400, "Give a reason");
        item.setStatus(PayoutItemStatus.CANCELLED);
        item.setFailureReason(request.note().trim());
        itemRepository.save(item);
        eventRepository.save(PayoutEventEntity.of(item, PayoutEventAction.MANUAL, "CANCELLED", null, request.note().trim(), access.userId()));
        audit.log(access.userId(), AuditAction.HR_PAYOUT_PAYMENT_CHANGED, "PayoutItem", itemId, Map.of("operation", "TAKEN_OUT"));
        refreshBatch(batch);
        return itemView(item, true);
    }

    private void verify(PayoutItemEntity item, UUID actorId) {
        Optional<PayoutProvider.TransferResult> r;
        try {
            r = provider.verifyTransfer(item.getReference());
        } catch (PayoutProvider.Unavailable e) {
            newTx.executeWithoutResult(s -> {
                PayoutItemEntity locked = itemRepository.lockById(item.getId()).orElseThrow();
                locked.setLastCheckedAt(Instant.now());
                eventRepository.save(PayoutEventEntity.of(locked, PayoutEventAction.VERIFY, "UNAVAILABLE", null, e.getMessage(), actorId));
            });
            throw new ApiException(503, "Could not reach the payout provider; the status is unchanged");
        }
        if (r.isPresent()) {
            apply(item.getId(), r.get(), PayoutEventAction.VERIFY, actorId, null);
        } else {
            newTx.executeWithoutResult(s -> {
                PayoutItemEntity locked = itemRepository.lockById(item.getId()).orElseThrow();
                locked.setLastCheckedAt(Instant.now());
                if (locked.getStatus() == PayoutItemStatus.PROCESSING) {
                    locked.setStatusUnknown(true);
                    locked.setFailureReason("The provider has no transfer with this reference yet. Retry sends it (same reference, so it cannot be paid twice).");
                }
                eventRepository.save(PayoutEventEntity.of(locked, PayoutEventAction.VERIFY, "NOT_FOUND", null, null, actorId));
            });
        }
    }

    /** Reconciliation: re-checks payments in flight that have not been confirmed for a while. Never resends anything. */
    @Scheduled(fixedDelayString = "${payroll.disbursement.reconcile-delay-ms:300000}", initialDelayString = "${payroll.disbursement.reconcile-initial-delay-ms:120000}")
    public void reconcile() {
        if (!provider.configured()) return;
        Instant before = Instant.now().minus(Duration.ofMinutes(settings.payroll().payoutCheckAfterMinutes()));
        List<PayoutItemEntity> stale = newTx.execute(s -> itemRepository.findStale(PayoutItemStatus.PROCESSING, before));
        for (PayoutItemEntity item : Objects.requireNonNull(stale)) {
            try {
                verify(item, null);
            } catch (ApiException e) {
                log.warn("Payout reconciliation could not check {}: {}", item.getReference(), e.getMessage());
            } catch (RuntimeException e) {
                log.error("Payout reconciliation failed for {}", item.getReference(), e);
            }
        }
    }

    /** Provider callbacks ({@code transfer.success|failed|reversed}); the signature was checked by the webhook endpoint. */
    @Override
    public boolean handles(String event) {
        return event != null && event.startsWith("transfer.");
    }

    @Override
    public void onTransferEvent(JsonNode root) {
        JsonNode data = root.path("data");
        String reference = data.path("reference").asText("");
        if (reference.isBlank()) return;
        String eventId = root.path("event").asText("") + ":" + data.path("id").asText(reference) + ":" + data.path("status").asText("");
        if (eventRepository.existsByProviderEventId(eventId)) return;
        Optional<PayoutItemEntity> item = itemRepository.findByReference(reference);
        PayoutProvider.TransferResult r = PaystackPayoutProvider.result(data, root.path("event").asText(""));
        if (item.isPresent()) {
            apply(item.get().getId(), r, PayoutEventAction.CALLBACK, null, eventId);
            return;
        }
        // Not the current attempt of any payment: an earlier attempt. Record it; a late success means a possible double payment.
        newTx.executeWithoutResult(s -> eventRepository.findFirstByReference(reference)
                .flatMap(e -> itemRepository.findById(e.getItemId()))
                .ifPresent(old -> {
                    PayoutEventEntity ev = PayoutEventEntity.of(old, PayoutEventAction.CALLBACK, "EARLIER_ATTEMPT", r.providerStatus(),
                            "Callback for earlier reference " + reference, null);
                    eventRepository.save(ev);
                    if (r.state() == PayoutProvider.State.SUCCESSFUL) {
                        old.setFailureReason("An earlier attempt (" + reference + ") was reported successful: check for a double payment.");
                        itemRepository.save(old);
                        audit.log(null, AuditAction.HR_PAYOUT_PAYMENT_CHANGED, "PayoutItem", old.getId(),
                                Map.of("operation", "EARLIER_ATTEMPT_SUCCEEDED", "reference", reference));
                        log.error("Payout {}: earlier attempt {} reported successful; possible double payment", old.getId(), reference);
                    }
                }));
    }

    // ================================================================ queries

    @Transactional(readOnly = true)
    public List<BatchSummary> list(UserPrincipal principal, UUID runId) {
        HrAccess access = accessService.requireAny(principal, HrPermission.PAYROLL_PAY, HrPermission.PAYROLL_APPROVE, HrPermission.PAYROLL_VIEW);
        List<PayoutBatchEntity> rows = runId == null ? batchRepository.findAllByOrderByCreatedAtDesc() : batchRepository.findByRunIdOrderByCreatedAtDesc(runId);
        return rows.stream().filter(b -> access.canSeeBranch(b.getBranchId())).map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public BatchDetail get(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.requireAny(principal, HrPermission.PAYROLL_PAY, HrPermission.PAYROLL_APPROVE, HrPermission.PAYROLL_VIEW);
        return detail(batch(access, id));
    }

    /** Payslips that are in a payout batch that is not finished with them (manual "mark paid" must leave them alone). */
    @Transactional(readOnly = true)
    public Set<UUID> lockedPayslips(Collection<UUID> payslipIds) {
        if (payslipIds.isEmpty()) return Set.of();
        List<PayoutItemEntity> items = itemRepository.findByPayslipIdIn(payslipIds);
        Map<UUID, PayoutBatchEntity> batches = batchRepository.findAllById(items.stream().map(PayoutItemEntity::getBatchId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(PayoutBatchEntity::getId, Function.identity()));
        Set<UUID> locked = new HashSet<>();
        for (PayoutItemEntity i : items) {
            PayoutBatchEntity b = batches.get(i.getBatchId());
            boolean batchOpen = b != null && b.getStatus() != PayoutBatchStatus.CANCELLED;
            // Failed or reversed payments still in their batch can be retried there: take them out before paying another way.
            if (batchOpen && LOCKS_PAYSLIP.contains(i.getStatus())) locked.add(i.getPayslipId());
        }
        return locked;
    }

    // ================================================================ helpers

    record Destination(PaymentMethod method, String accountName, String accountNumber, String code, String label, String fingerprint, String problem) {
        static Destination problem(String why) {
            return new Destination(null, null, null, null, null, null, why);
        }
    }

    Destination destination(EmployeeEntity e) {
        PaymentMethod m = e.getPayoutMethod();
        if (m == null) return Destination.problem("No payout details");
        if (m == PaymentMethod.CASH) return Destination.problem("Paid in cash");
        if (m != PaymentMethod.BANK && m != PaymentMethod.MOBILE_MONEY) return Destination.problem("Payout method cannot be paid through the provider");
        String name = m == PaymentMethod.BANK && e.getBankAccountName() != null && !e.getBankAccountName().isBlank() ? e.getBankAccountName().trim() : e.fullName();
        String number;
        String code;
        String label;
        if (m == PaymentMethod.BANK) {
            number = e.getBankAccountNumber() == null ? null : e.getBankAccountNumber().replaceAll("\\s", "");
            if (number == null || number.isBlank()) return Destination.problem("Bank account number missing");
            if (e.getBankCode() == null || e.getBankCode().isBlank()) return Destination.problem("Choose the bank from the provider's list in the payout details");
            code = e.getBankCode().trim();
            label = (e.getBankName() == null ? "Bank" : e.getBankName()) + " " + mask(number);
        } else {
            number = e.getMomoNumber() == null ? null : e.getMomoNumber().replaceAll("\\D", "");
            if (number == null || number.isBlank()) return Destination.problem("Mobile Money number missing");
            if (number.startsWith("233") && number.length() == 12) number = "0" + number.substring(3);
            Optional<String> network = provider.mobileMoneyCode(e.getMomoNetwork());
            if (network.isEmpty()) return Destination.problem("Mobile Money network not supported for payouts");
            code = network.get();
            label = e.getMomoNetwork() + " " + mask(number);
        }
        String fingerprint = encryptor.fingerprint(m.name() + "|" + code + "|" + number + "|" + name.toLowerCase(Locale.ROOT));
        return new Destination(m, name, number, code, label, fingerprint, null);
    }

    private List<String> changedDestinations(List<PayoutItemEntity> items) {
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(items.stream().map(PayoutItemEntity::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));
        List<String> changed = new ArrayList<>();
        for (PayoutItemEntity i : items) {
            EmployeeEntity e = employees.get(i.getEmployeeId());
            Destination d = e == null ? null : destination(e);
            if (d == null || d.problem() != null || !d.fingerprint().equals(i.getDestinationFingerprint())) {
                changed.add(e == null ? "an employee" : e.fullName());
            }
        }
        return changed;
    }

    private void refreshBatch(PayoutBatchEntity batch) {
        if (NOT_STARTED.contains(batch.getStatus()) || batch.getStatus() == PayoutBatchStatus.CANCELLED) return;
        List<PayoutItemEntity> items = itemRepository.findByBatchIdOrderByCreatedAtAsc(batch.getId());
        boolean inFlight = items.stream().anyMatch(i -> i.getStatus() == PayoutItemStatus.QUEUED || i.getStatus() == PayoutItemStatus.PROCESSING);
        PayoutBatchStatus next;
        if (inFlight) {
            next = PayoutBatchStatus.PROCESSING;
        } else if (items.stream().anyMatch(i -> i.getStatus() == PayoutItemStatus.FAILED || i.getStatus() == PayoutItemStatus.REVERSED)) {
            next = PayoutBatchStatus.FAILED;
        } else {
            next = PayoutBatchStatus.SUCCESSFUL;
        }
        if (next != batch.getStatus()) {
            batch.setStatus(next);
            batch.setCompletedAt(next == PayoutBatchStatus.PROCESSING ? null : Instant.now());
            batchRepository.save(batch);
            log(null, batch, next.name(), null);
        }
    }

    private void recount(PayoutBatchEntity batch, List<PayoutItemEntity> items) {
        batch.setItemCount(items.size());
        batch.setTotalAmount(items.stream().map(PayoutItemEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private String nextNumber() {
        String prefix = "PB-" + LocalDate.now(zone).format(DateTimeFormatter.ofPattern("yyyyMM")) + "-";
        return prefix + String.format("%04d", batchRepository.countByBatchNumberStartingWith(prefix) + 1);
    }

    static String reference(UUID itemId, int attempt) {
        return "prl-" + itemId.toString().replace("-", "") + "-" + attempt;
    }

    private String currencyOf(PayoutItemEntity item) {
        return batchRepository.findById(item.getBatchId()).map(PayoutBatchEntity::getCurrency).orElse("GHS");
    }

    private PayoutBatchEntity batch(HrAccess access, UUID id) {
        PayoutBatchEntity b = batchRepository.findById(id).orElseThrow(() -> new ApiException(404, "Payout batch not found"));
        if (!access.canSeeBranch(b.getBranchId())) throw new ApiException(404, "Payout batch not found");
        return b;
    }

    private PayoutItemEntity item(HrAccess access, UUID id) {
        PayoutItemEntity i = itemRepository.findById(id).orElseThrow(() -> new ApiException(404, "Payment not found"));
        batch(access, i.getBatchId());
        return i;
    }

    /** Audit without amounts or account details. */
    private void log(UUID actorId, PayoutBatchEntity batch, String operation, Map<String, ?> extra) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("operation", operation);
        meta.put("batchNumber", batch.getBatchNumber());
        meta.put("runId", batch.getRunId().toString());
        if (extra != null) meta.putAll(extra);
        audit.log(actorId, AuditAction.HR_PAYOUT_BATCH_CHANGED, "PayoutBatch", batch.getId(), meta);
    }

    static String mask(String number) {
        if (number == null || number.length() <= 4) return "****";
        return "****" + number.substring(number.length() - 4);
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private BatchSummary summary(PayoutBatchEntity b) {
        List<PayoutItemEntity> items = itemRepository.findByBatchIdOrderByCreatedAtAsc(b.getId());
        Map<PayoutItemStatus, Long> counts = items.stream().collect(Collectors.groupingBy(PayoutItemEntity::getStatus, () -> new EnumMap<>(PayoutItemStatus.class), Collectors.counting()));
        BigDecimal paid = items.stream().filter(i -> i.getStatus() == PayoutItemStatus.SUCCESSFUL).map(PayoutItemEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        PayrollRunEntity run = runRepository.findById(b.getRunId()).orElse(null);
        Map<UUID, String> users = userNames(Arrays.asList(b.getCreatedBy(), b.getSubmittedBy(), b.getApprovedBy(), b.getStartedBy(), b.getCancelledBy()));
        long unknown = items.stream().filter(PayoutItemEntity::isStatusUnknown).count();
        return new BatchSummary(b.getId(), b.getBatchNumber(), b.getRunId(), run == null ? null : run.getRunNumber(),
                branchRepository.findById(b.getBranchId()).map(BranchEntity::getName).orElse(null), b.getStatus(), b.getProvider(), b.getCurrency(),
                b.getTotalAmount(), paid, b.getItemCount(), counts, unknown,
                users.get(b.getCreatedBy()), b.getCreatedAt(), users.get(b.getSubmittedBy()), b.getSubmittedAt(),
                users.get(b.getApprovedBy()), b.getApprovedAt(), b.getDecisionNote(), users.get(b.getStartedBy()), b.getStartedAt(),
                b.getCompletedAt(), users.get(b.getCancelledBy()), b.getCancelledAt(), b.getCancelReason());
    }

    private BatchDetail detail(PayoutBatchEntity b) {
        List<PayoutItemEntity> items = itemRepository.findByBatchIdOrderByCreatedAtAsc(b.getId());
        Map<UUID, List<PayoutEventEntity>> events = eventRepository.findByItemIdInOrderByCreatedAtAsc(items.stream().map(PayoutItemEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(PayoutEventEntity::getItemId));
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(items.stream().map(PayoutItemEntity::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));
        List<ItemView> views = items.stream().map(i -> itemView(i, employees.get(i.getEmployeeId()), events.getOrDefault(i.getId(), List.of())))
                .sorted(Comparator.comparing(ItemView::employeeName)).toList();
        return new BatchDetail(summary(b), views, provider.name(), provider.configured(), provider.unavailableReason());
    }

    private ItemView itemView(PayoutItemEntity i, boolean withEvents) {
        return itemView(i, employeeRepository.findById(i.getEmployeeId()).orElse(null),
                withEvents ? eventRepository.findByItemIdInOrderByCreatedAtAsc(List.of(i.getId())) : List.of());
    }

    private ItemView itemView(PayoutItemEntity i, EmployeeEntity e, List<PayoutEventEntity> events) {
        return new ItemView(i.getId(), i.getBatchId(), i.getPayslipId(), i.getEmployeeId(), e == null ? "Unknown" : e.fullName(),
                e == null ? null : e.getEmployeeNumber(), i.getAmount(), i.getMethod(), i.getDestinationLabel(), i.getStatus(), i.isStatusUnknown(),
                i.getAttempt(), i.getReference(), i.getProviderStatus(), i.getFailureReason(), i.getSentAt(), i.getLastCheckedAt(), i.getCompletedAt(),
                events.stream().map(ev -> new EventView(ev.getReference(), ev.getAction(), ev.getOutcome(), ev.getProviderStatus(), ev.getMessage(), ev.getCreatedAt())).toList());
    }

    private Map<UUID, String> userNames(List<UUID> ids) {
        // HashMap: callers look up possibly-null ids, which immutable maps reject.
        Map<UUID, String> names = new HashMap<>();
        List<UUID> real = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (!real.isEmpty()) userRepository.findAllById(real).forEach(u -> names.put(u.getId(), u.getName()));
        return names;
    }

    // ================================================================ DTOs

    public record ProviderInfo(String name, boolean configured, String message) {}

    public record CreateRequest(@NotNull UUID runId, @Size(max = 1000) List<UUID> payslipIds) {}

    public record ApproveRequest(@NotNull BigDecimal confirmTotal, @Size(max = 500) String note) {}

    public record NoteRequest(@Size(max = 500) String note) {}

    public record Excluded(UUID employeeId, String employeeName, String reason) {}

    public record CreateResult(BatchDetail batch, List<Excluded> excluded) {}

    public record BatchSummary(UUID id, String batchNumber, UUID runId, String runNumber, String branchName, PayoutBatchStatus status,
                               String provider, String currency, BigDecimal total, BigDecimal paid, int payments,
                               Map<PayoutItemStatus, Long> byStatus, long unconfirmed,
                               String createdBy, Instant createdAt, String submittedBy, Instant submittedAt, String approvedBy, Instant approvedAt,
                               String decisionNote, String startedBy, Instant startedAt, Instant completedAt, String cancelledBy,
                               Instant cancelledAt, String cancelReason) {}

    public record EventView(String reference, PayoutEventAction action, String outcome, String providerStatus, String message, Instant at) {}

    public record ItemView(UUID id, UUID batchId, UUID payslipId, UUID employeeId, String employeeName, String employeeNumber, BigDecimal amount,
                           PaymentMethod method, String destination, PayoutItemStatus status, boolean statusUnknown, int attempt, String reference,
                           String providerStatus, String failureReason, Instant sentAt, Instant lastCheckedAt, Instant completedAt,
                           List<EventView> events) {}

    public record BatchDetail(BatchSummary summary, List<ItemView> items, String provider, boolean providerConfigured, String providerMessage) {}
}

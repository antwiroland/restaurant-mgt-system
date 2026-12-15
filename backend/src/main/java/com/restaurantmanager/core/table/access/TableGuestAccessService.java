package com.restaurantmanager.core.table.access;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.SecureCodes;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.order.OrderRepository;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.RestaurantTableRepository;
import com.restaurantmanager.core.table.TableSittingService;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who may see a table's orders from its QR code.
 *
 * <p>The QR code is on the table, so anyone can scan it. Before any order, bill, course or waiter request of the
 * table is shown, the guest enters their phone number:
 * <ul>
 *   <li>Table with an open sitting (orders not yet settled): the number must be one of the phone numbers on that
 *       sitting's orders. Otherwise the answer is the same generic "Table Occupied" message, whatever the reason.</li>
 *   <li>Table with nothing open: any valid number starts a new sitting; there is nothing to see yet.</li>
 * </ul>
 * A successful check returns an opaque access token for this table only (sent back in {@value #HEADER}). Every
 * guarded request checks the token again against the table's <em>current</em> sitting, so once the party pays and
 * leaves, or staff close the table, their token shows nothing of the next party. Only keyed hashes of the token and
 * the phone number are stored; phone numbers are never logged in full.
 */
@Service
public class TableGuestAccessService {
    public static final String HEADER = "X-Table-Access";
    public static final String OCCUPIED = "Table Occupied. Please scan a different table.";
    public static final String VERIFY_FIRST = "Enter your phone number to open this table";

    private static final Logger log = LoggerFactory.getLogger(TableGuestAccessService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TableGuestAccessRepository repository;
    private final RestaurantTableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final TableSittingService sitting;
    private final SecureCodes codes;
    private final UserRepository userRepository;
    private final Duration ttl;
    private final int maxFailures;
    private final Duration failureWindow;
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    public TableGuestAccessService(TableGuestAccessRepository repository, RestaurantTableRepository tableRepository,
                                   OrderRepository orderRepository, TableSittingService sitting, SecureCodes codes,
                                   UserRepository userRepository,
                                   @Value("${app.table-access.ttl-minutes:480}") long ttlMinutes,
                                   @Value("${app.table-access.max-failures:5}") int maxFailures,
                                   @Value("${app.table-access.failure-window-minutes:15}") long failureWindowMinutes) {
        this.repository = repository;
        this.tableRepository = tableRepository;
        this.orderRepository = orderRepository;
        this.sitting = sitting;
        this.codes = codes;
        this.userRepository = userRepository;
        this.ttl = Duration.ofMinutes(ttlMinutes);
        this.maxFailures = maxFailures;
        this.failureWindow = Duration.ofMinutes(failureWindowMinutes);
    }

    // ------------------------------------------------------------ scanning and verifying

    /** Whether the table has a party whose orders are still open: a scan then needs their phone number. */
    @Transactional(readOnly = true)
    public boolean occupied(RestaurantTableEntity table) {
        return !openSitting(table).isEmpty();
    }

    /** {@link #occupied(RestaurantTableEntity)} for the table behind a QR token. */
    @Transactional(readOnly = true)
    public boolean occupied(String tableToken) {
        return occupied(table(tableToken));
    }

    /**
     * Checks a phone number for the table behind {@code tableToken} and, when it belongs there, issues an access
     * token. {@code client} identifies the caller for the failed-attempt limit (IP address).
     */
    @Transactional
    public AccessGrant verify(String tableToken, String rawPhone, String client) {
        return verify(tableToken, rawPhone, client, null);
    }

    /**
     * As {@link #verify(String, String, String)}. When the device already holds a usable access token for this table
     * and the same number ({@code currentToken}), that token is returned again instead of issuing another: pressing
     * Continue twice, or checking again after a refresh, never piles up grants.
     */
    @Transactional
    public AccessGrant verify(String tableToken, String rawPhone, String client, String currentToken) {
        RestaurantTableEntity table = table(tableToken);
        String failureKey = table.getId() + "|" + Objects.requireNonNullElse(client, "?");
        if (tooManyFailures(failureKey)) {
            throw new ApiException(429, "Too many attempts. Please wait a few minutes and try again.");
        }
        String phone = PhoneNormalizer.tryNormalize(rawPhone)
                .orElseThrow(() -> new ApiException(400, "Enter a valid phone number, e.g. 024 123 4567"));
        if (table.getStatus() == TableStatus.CLOSED) {
            throw new ApiException(409, "This table is not taking orders right now. Please ask a member of staff.");
        }
        List<OrderEntity> open = openSitting(table);
        boolean joining = !open.isEmpty();
        String phoneHash = phoneHash(phone);
        if (joining && !phoneHashes(open).contains(phoneHash)) {
            recordFailure(failureKey);
            log.info("Table {} access refused: phone ending {} is not on the open sitting", table.getNumber(), tail(phone));
            throw new ApiException(403, OCCUPIED);
        }
        failures.remove(failureKey);

        if (currentToken != null && !currentToken.isBlank()) {
            var existing = repository.findByTokenHash(tokenHash(currentToken.trim()))
                    .filter(g -> g.getTableId().equals(table.getId()) && g.usable(Instant.now()) && phoneHash.equals(g.getPhoneHash()));
            if (existing.isPresent()) {
                touch(existing.get());
                return new AccessGrant(currentToken.trim(), existing.get().getExpiresAt(), table.getNumber(), joining);
            }
        }

        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        TableGuestAccessEntity grant = new TableGuestAccessEntity();
        grant.setTableId(table.getId());
        grant.setTokenHash(tokenHash(token));
        grant.setPhoneHash(phoneHash);
        grant.setExpiresAt(Instant.now().plus(ttl));
        repository.save(grant);
        return new AccessGrant(token, grant.getExpiresAt(), table.getNumber(), joining);
    }

    // ------------------------------------------------------------ checking a request

    /**
     * The verified guest for a request to the table's guest pages, or 403 when the token is missing, expired, for
     * another table, or for a party that is no longer the one sitting there.
     */
    @Transactional
    public Guest require(String tableToken, String accessToken) {
        RestaurantTableEntity table = table(tableToken);
        TableGuestAccessEntity grant = grant(table, accessToken);
        List<OrderEntity> open = openSitting(table);
        if (!open.isEmpty() && !phoneHashes(open).contains(grant.getPhoneHash())) {
            // a later party sits at the table now: this guest's visit is over
            throw new ApiException(403, VERIFY_FIRST);
        }
        touch(grant);
        return new Guest(table.getId(), grant.getPhoneHash());
    }

    /**
     * Like {@link #require} for a request about one order: the order must be at this table and carry the verified
     * phone number, or belong to the open sitting the guest verified for. A guest can still rate or pay their own
     * order after the table has moved on, but never anyone else's.
     */
    @Transactional
    public Guest requireForOrder(String tableToken, String accessToken, UUID orderId) {
        RestaurantTableEntity table = table(tableToken);
        TableGuestAccessEntity grant = grant(table, accessToken);
        OrderEntity order = orderRepository.findById(orderId).orElseThrow(() -> new ApiException(404, "Order not found"));
        if (order.getTable() == null || !table.getId().equals(order.getTable().getId())) {
            throw new ApiException(404, "Order not found");
        }
        boolean own = phoneHashes(List.of(order)).contains(grant.getPhoneHash());
        if (!own) {
            List<OrderEntity> open = openSitting(table);
            boolean inSitting = open.stream().anyMatch(o -> o.getId().equals(orderId));
            if (!inSitting || !phoneHashes(open).contains(grant.getPhoneHash())) {
                throw new ApiException(404, "Order not found");
            }
        }
        touch(grant);
        return new Guest(table.getId(), grant.getPhoneHash());
    }

    /**
     * A signed-in customer ordering to a table from the app. The table comes from its QR token only (a bare table id
     * from the client is not trusted). When another party's orders are open there, the customer must be part of that
     * party: their account phone is on its orders, or they verified a number for this table.
     */
    @Transactional
    public void requireForCustomerOrder(String tableToken, UUID tableId, String accessToken, UUID customerId) {
        if (tableToken == null || tableToken.isBlank()) {
            throw new ApiException(400, "Scan the table's QR code to order to it");
        }
        RestaurantTableEntity table = table(tableToken);
        if (tableId != null && !tableId.equals(table.getId())) {
            throw new ApiException(400, "Scan the table's QR code to order to it");
        }
        List<OrderEntity> open = openSitting(table);
        if (open.isEmpty()) {
            return;
        }
        // their own orders are in the session, or their account phone is on it
        boolean member = open.stream().anyMatch(o -> customerId.equals(o.getCustomerUserId()));
        if (!member) {
            String accountPhone = userRepository.findById(customerId).map(u -> u.getPhone()).orElse(null);
            member = PhoneNormalizer.tryNormalize(accountPhone)
                    .map(p -> phoneHashes(open).contains(phoneHash(p))).orElse(false);
        }
        if (member) {
            return;
        }
        if (accessToken == null || accessToken.isBlank()) {
            throw new ApiException(403, OCCUPIED);
        }
        require(tableToken, accessToken);
    }

    /** A guest placing an order must order under the phone number they verified. */
    public void requireSamePhone(Guest guest, String rawPhone) {
        String phone = PhoneNormalizer.tryNormalize(rawPhone)
                .orElseThrow(() -> new ApiException(400, "Enter a valid phone number, e.g. 024 123 4567"));
        if (!phoneHash(phone).equals(guest.phoneHash())) {
            throw new ApiException(403, "Order with the phone number you entered for this table");
        }
    }

    @Scheduled(cron = "${app.table-access.purge-cron:0 40 3 * * *}", zone = "${app.timezone:Africa/Accra}")
    @Transactional
    public void purgeExpired() {
        int removed = repository.deleteExpiredBefore(Instant.now().minus(Duration.ofDays(1)));
        if (removed > 0) {
            log.info("Removed {} expired table access grants", removed);
        }
    }

    // ------------------------------------------------------------ helpers

    private RestaurantTableEntity table(String tableToken) {
        if (tableToken == null || tableToken.isBlank()) {
            throw new ApiException(404, "Table not found");
        }
        return tableRepository.findByQrToken(tableToken.trim()).orElseThrow(() -> new ApiException(404, "Table not found"));
    }

    private TableGuestAccessEntity grant(RestaurantTableEntity table, String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new ApiException(403, VERIFY_FIRST);
        }
        TableGuestAccessEntity grant = repository.findByTokenHash(tokenHash(accessToken.trim()))
                .orElseThrow(() -> new ApiException(403, VERIFY_FIRST));
        if (!grant.getTableId().equals(table.getId()) || !grant.usable(Instant.now())) {
            throw new ApiException(403, VERIFY_FIRST);
        }
        return grant;
    }

    private void touch(TableGuestAccessEntity grant) {
        Instant now = Instant.now();
        if (grant.getLastUsedAt() == null || grant.getLastUsedAt().isBefore(now.minusSeconds(60))) {
            grant.setLastUsedAt(now);
            repository.save(grant);
        }
    }

    private List<OrderEntity> openSitting(RestaurantTableEntity table) {
        return sitting.visibleToGuests(table, orderRepository.findByTableIdOrderByCreatedAtAsc(table.getId()));
    }

    /** Hashes of every phone number on the orders: the customer's account phone and the number the guest gave. */
    private Set<String> phoneHashes(List<OrderEntity> orders) {
        Set<String> hashes = new HashSet<>();
        for (OrderEntity order : orders) {
            for (String raw : new String[]{order.getCustomerPhone(), order.getGuestPhone()}) {
                PhoneNormalizer.tryNormalize(raw).ifPresent(p -> hashes.add(phoneHash(p)));
            }
        }
        return hashes;
    }

    private String phoneHash(String e164) {
        return codes.hash("table-guest-phone:" + e164);
    }

    private String tokenHash(String token) {
        return codes.hash("table-guest-access:" + token);
    }

    private boolean tooManyFailures(String key) {
        Deque<Instant> attempts = failures.get(key);
        if (attempts == null) {
            return false;
        }
        synchronized (attempts) {
            Instant cutoff = Instant.now().minus(failureWindow);
            while (!attempts.isEmpty() && attempts.peekFirst().isBefore(cutoff)) {
                attempts.pollFirst();
            }
            return attempts.size() >= maxFailures;
        }
    }

    private void recordFailure(String key) {
        Deque<Instant> attempts = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (attempts) {
            attempts.addLast(Instant.now());
        }
    }

    private static String tail(String phone) {
        return phone.length() <= 3 ? "***" : phone.substring(phone.length() - 3);
    }

    /** The plain token goes to the guest once and is never stored. */
    public record AccessGrant(String accessToken, Instant expiresAt, String tableNumber, boolean joinedExistingSession) {}

    public record Guest(UUID tableId, String phoneHash) {}
}

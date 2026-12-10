package com.restaurantmanager.core.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.common.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Keeps a signed-in customer's cart on the server so it follows them between web and mobile and survives sign-out.
 * The cart is what they were building; prices and promos in it are re-quoted by the order service before use.
 */
@Service
public class CustomerCartService {
    static final int MAX_BYTES = 32 * 1024;

    private final CustomerCartRepository repository;
    private final ObjectMapper objectMapper;

    public CustomerCartService(CustomerCartRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** {@code payload} is an empty object and {@code version} 0 when nothing is saved. */
    public record CartResponse(JsonNode payload, long version, Instant updatedAt) {
    }

    @Transactional(readOnly = true)
    public CartResponse get(UUID userId) {
        return repository.findById(userId).map(this::toResponse)
                .orElseGet(() -> new CartResponse(objectMapper.createObjectNode(), 0, null));
    }

    /**
     * Saves the cart if {@code expectedVersion} is the version stored (0 for "nothing saved yet"); otherwise 409 so
     * the client can load the newer cart instead of overwriting another device's changes.
     */
    @Transactional
    public CartResponse save(UUID userId, JsonNode payload, Long expectedVersion) {
        String json = StoredJson.object(objectMapper, payload, MAX_BYTES);
        long expected = expectedVersion == null ? 0 : expectedVersion;
        CustomerCartEntity cart = repository.lockByUserId(userId).orElse(null);
        long current = cart == null ? 0 : cart.getVersion();
        if (current != expected) {
            throw new ApiException(409, "Your cart was changed on another device. Reload it to continue.");
        }
        if (cart == null) {
            cart = new CustomerCartEntity(userId);
        }
        cart.setPayload(json);
        cart.setVersion(current + 1);
        cart.setUpdatedAt(Instant.now());
        return toResponse(repository.saveAndFlush(cart));
    }

    @Transactional
    public void clear(UUID userId) {
        repository.findById(userId).ifPresent(repository::delete);
    }

    private CartResponse toResponse(CustomerCartEntity cart) {
        return new CartResponse(StoredJson.read(objectMapper, cart.getPayload()), cart.getVersion(), cart.getUpdatedAt());
    }
}

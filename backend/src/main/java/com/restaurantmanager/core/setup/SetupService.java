package com.restaurantmanager.core.setup;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.profile.RestaurantProfileService;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * One-time creation of the first administrator.
 *
 * <p>Setup is open only while there is no active administrator. It always needs a setup token:
 * <ul>
 *   <li>{@code SETUP_TOKEN} (property {@code app.setup.token}) when the operator configures one, or</li>
 *   <li>on a fresh installation without one, a random token generated at startup and written once to the server log,
 *       so only someone who can read the server's log can claim the installation.</li>
 * </ul>
 * Recovery (setup was done once but no active administrator is left) accepts only a configured {@code SETUP_TOKEN}:
 * a generated token is never offered again after the first setup.
 */
@Service
public class SetupService {
    private static final Logger log = LoggerFactory.getLogger(SetupService.class);
    private static final java.util.regex.Pattern STRONG_PASSWORD =
            java.util.regex.Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{10,128}$");

    private final SystemSetupRepository setupRepository;
    private final UserRepository userRepository;
    private final BranchRepository branchRepository;
    private final RestaurantProfileService profileService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final String configuredToken;
    private final SecureRandom random = new SecureRandom();
    /** Generated on a fresh installation when no SETUP_TOKEN is configured; cleared once setup completes. */
    private volatile String generatedToken;

    public SetupService(SystemSetupRepository setupRepository, UserRepository userRepository,
                        BranchRepository branchRepository, RestaurantProfileService profileService,
                        PasswordEncoder passwordEncoder, AuditService auditService,
                        @Value("${app.setup.token:}") String configuredToken) {
        this.setupRepository = setupRepository;
        this.userRepository = userRepository;
        this.branchRepository = branchRepository;
        this.profileService = profileService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.configuredToken = configuredToken == null ? "" : configuredToken.trim();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void announceSetup() {
        SetupStatus status = status();
        if (!status.setupRequired()) {
            return;
        }
        if (!configuredToken.isEmpty()) {
            log.warn("No active administrator. Open /setup in the web app and use the SETUP_TOKEN you configured.");
        } else if (status.mode() == SetupMode.INITIAL) {
            log.warn("""

                    ================================================================
                     No administrator yet. Create one at /setup with this one-time
                     setup token (valid until setup completes or the server restarts):
                       {}
                    ================================================================""", issueGeneratedToken());
        } else {
            log.warn("No active administrator is left. To recover, set SETUP_TOKEN, restart, and open /setup.");
        }
    }

    /** Creates (or returns) the startup token for a fresh installation. Package-private for tests. */
    synchronized String issueGeneratedToken() {
        if (generatedToken == null) {
            byte[] bytes = new byte[24];
            random.nextBytes(bytes);
            generatedToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
        return generatedToken;
    }

    @Transactional(readOnly = true)
    public SetupStatus status() {
        boolean adminExists = userRepository.existsByRoleAndActiveTrue(Role.ADMIN);
        if (adminExists) {
            return new SetupStatus(false, SetupMode.COMPLETE, false);
        }
        boolean completedBefore = setupRepository.findById(SystemSetupEntity.SINGLETON_ID)
                .map(s -> s.getCompletedAt() != null).orElse(false);
        if (completedBefore) {
            // Recovery is open only to an operator who configured SETUP_TOKEN on the server.
            return new SetupStatus(!configuredToken.isEmpty(), SetupMode.RECOVERY, !configuredToken.isEmpty());
        }
        return new SetupStatus(true, SetupMode.INITIAL, !configuredToken.isEmpty());
    }

    @Transactional
    public SetupResult complete(SetupRequest request, String token, String ipAddress) {
        SystemSetupEntity setup = lockSetupRow();
        // Checked under the row lock: a second concurrent request waits here and then sees the first one's administrator.
        if (userRepository.existsByRoleAndActiveTrue(Role.ADMIN)) {
            throw new ApiException(409, "Setup is already complete. Sign in with an administrator account");
        }
        boolean recovery = setup.getCompletedAt() != null;
        if (!tokenMatches(token, recovery)) {
            throw new ApiException(403, recovery
                    ? "Recovery needs the SETUP_TOKEN configured on the server"
                    : "The setup token is not valid");
        }
        if (!STRONG_PASSWORD.matcher(request.admin().password()).matches()) {
            throw new ApiException(400, "Use a password of at least 10 characters with letters and numbers");
        }
        String phone = PhoneNormalizer.canonical(request.admin().phone());
        if (userRepository.existsByPhoneAnyFormat(request.admin().phone())) {
            throw new ApiException(409, "That phone number already has an account");
        }
        String email = blankToNull(request.admin().email());
        if (email != null && userRepository.existsByEmail(email)) {
            throw new ApiException(409, "That email address already has an account");
        }

        UserEntity admin = new UserEntity();
        admin.setName(request.admin().name().trim());
        admin.setPhone(phone);
        admin.setEmail(email);
        admin.setRole(Role.ADMIN);
        admin.setPasswordHash(passwordEncoder.encode(request.admin().password()));
        admin = userRepository.save(admin);

        if (request.restaurant() != null) {
            RestaurantDetails r = request.restaurant();
            profileService.update(new RestaurantProfileService.ProfileRequest(r.name(), null, null, r.address(), r.phone(),
                    r.email(), null, null, r.currency(), List.of(), null, null, null), admin.getId());
        }
        BranchEntity branch = null;
        if (request.branch() != null) {
            String code = request.branch().code().trim().toUpperCase();
            branch = branchRepository.findByCodeIgnoreCase(code).orElse(null);
            if (branch == null) {
                branch = new BranchEntity();
                branch.setCode(code);
                branch.setName(request.branch().name().trim());
                branch.setActive(true);
                branch = branchRepository.save(branch);
            }
        }

        Instant now = Instant.now();
        if (recovery) {
            setup.setRecoveryCount(setup.getRecoveryCount() + 1);
            setup.setLastRecoveredAt(now);
        } else {
            setup.setCompletedAt(now);
            setup.setCompletedBy(admin.getId());
        }
        setupRepository.save(setup);
        auditService.log(admin, AuditAction.SYSTEM_SETUP_COMPLETED, "User", admin.getId(),
                "{\"mode\":\"" + (recovery ? "RECOVERY" : "INITIAL") + "\",\"branchCreated\":" + (branch != null) + "}", ipAddress);
        generatedToken = null;
        log.info("Setup completed ({}): administrator {} created", recovery ? "recovery" : "initial", admin.getId());
        return new SetupResult(admin.getId(), admin.getName(), admin.getPhone(), recovery ? SetupMode.RECOVERY : SetupMode.INITIAL,
                branch == null ? null : branch.getId());
    }

    private SystemSetupEntity lockSetupRow() {
        return setupRepository.lockById(SystemSetupEntity.SINGLETON_ID).orElseGet(() -> {
            try {
                // No row yet (database created without Flyway): create it; a racing insert fails on the primary key.
                setupRepository.saveAndFlush(new SystemSetupEntity());
            } catch (DataIntegrityViolationException ex) {
                throw new ApiException(409, "Setup is already in progress. Try again in a moment");
            }
            return setupRepository.lockById(SystemSetupEntity.SINGLETON_ID).orElseThrow();
        });
    }

    private boolean tokenMatches(String supplied, boolean recovery) {
        if (supplied == null || supplied.isBlank()) {
            return false;
        }
        String expected = !configuredToken.isEmpty() ? configuredToken : (recovery ? null : generatedToken);
        if (expected == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), supplied.trim().getBytes(StandardCharsets.UTF_8));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public enum SetupMode { INITIAL, RECOVERY, COMPLETE }

    /** {@code tokenConfigured}: the operator set SETUP_TOKEN (otherwise the token is in the server log). */
    public record SetupStatus(boolean setupRequired, SetupMode mode, boolean tokenConfigured) {}

    public record SetupRequest(@NotNull @Valid AdminDetails admin, @Valid RestaurantDetails restaurant, @Valid BranchDetails branch) {}

    public record AdminDetails(@NotBlank @Size(max = 120) String name,
                               @NotBlank @Size(max = 20) String phone,
                               @Email @Size(max = 255) String email,
                               @NotBlank @Size(max = 128) String password) {}

    public record RestaurantDetails(@NotBlank @Size(max = 120) String name,
                                    @Size(max = 255) String address,
                                    @Size(max = 40) String phone,
                                    @Email @Size(max = 160) String email,
                                    @Size(max = 8) String currency) {}

    public record BranchDetails(@NotBlank @Size(max = 30) @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "letters, numbers, - and _ only") String code,
                                @NotBlank @Size(max = 160) String name) {}

    public record SetupResult(UUID userId, String name, String phone, SetupMode mode, UUID branchId) {}
}

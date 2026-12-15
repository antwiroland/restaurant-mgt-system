package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.notification.email.SmtpMailClient;
import com.restaurantmanager.core.notification.sms.SmsGateway;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Settings in the admin dashboard. Each section checks its own view/manage access (SettingsAccessService). */
@RestController
@RequestMapping("/settings")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','HR','CHEF','STORE')")
public class SettingsController {
    private static final Logger log = LoggerFactory.getLogger(SettingsController.class);

    private final SettingsAdminService admin;
    private final SettingsGrantService grants;
    private final SmtpMailClient mail;
    private final SmsGateway sms;
    private final SettingsStaffDirectory staffDirectory;

    public SettingsController(SettingsAdminService admin, SettingsGrantService grants, SmtpMailClient mail, SmsGateway sms,
                              SettingsStaffDirectory staffDirectory) {
        this.admin = admin;
        this.grants = grants;
        this.mail = mail;
        this.sms = sms;
        this.staffDirectory = staffDirectory;
    }

    @GetMapping
    public SettingsAdminService.Overview overview(@AuthenticationPrincipal UserPrincipal p) {
        return admin.overview(p);
    }

    // ---------------------------------------------------------------- mail

    @GetMapping("/mail")
    public SettingsAdminService.MailView mail(@AuthenticationPrincipal UserPrincipal p) {
        return admin.mail(p);
    }

    @PutMapping("/mail")
    public SettingsAdminService.MailView updateMail(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.MailRequest r) {
        return admin.updateMail(p, r);
    }

    public record Outcome(boolean ok, String message) {
    }

    /** Connects to the server with the values on the form (saved or not). */
    @PostMapping("/mail/test-connection")
    public Outcome testConnection(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.MailRequest r) {
        EffectiveSettings.Mail candidate = admin.mailForTest(p, r);
        try {
            mail.testConnection(candidate);
            return new Outcome(true, "Connected to " + candidate.host() + ":" + candidate.port());
        } catch (Exception ex) {
            log.info("SMTP connection test to {}:{} failed: {}", candidate.host(), candidate.port(), ex.getMessage());
            return new Outcome(false, "Could not connect: " + rootMessage(ex));
        }
    }

    public record TestEmailRequest(@NotBlank @Email String to, @NotNull @Valid SettingsAdminService.MailRequest settings) {
    }

    @PostMapping("/mail/test-email")
    public Outcome testEmail(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody TestEmailRequest r) {
        EffectiveSettings.Mail candidate = admin.mailForTest(p, r.settings());
        try {
            mail.sendWith(candidate, r.to().trim(), "Test email", "This is a test email from the restaurant system. Mail settings work.");
            return new Outcome(true, "Test email sent to " + r.to().trim());
        } catch (Exception ex) {
            log.info("Test email via {}:{} failed: {}", candidate.host(), candidate.port(), ex.getMessage());
            return new Outcome(false, "Could not send: " + rootMessage(ex));
        }
    }

    // ---------------------------------------------------------------- payments

    @GetMapping("/payments")
    public SettingsAdminService.PaymentsView payments(@AuthenticationPrincipal UserPrincipal p) {
        return admin.payments(p);
    }

    @PutMapping("/payments")
    public SettingsAdminService.PaymentsView updatePayments(@AuthenticationPrincipal UserPrincipal p,
                                                            @Valid @RequestBody SettingsAdminService.PaymentsRequest r) {
        return admin.updatePayments(p, r);
    }

    // ---------------------------------------------------------------- orders and tables

    @GetMapping("/orders")
    public SettingsAdminService.OrdersView orders(@AuthenticationPrincipal UserPrincipal p, @RequestParam(required = false) UUID branchId) {
        return admin.orders(p, branchId);
    }

    @PutMapping("/orders")
    public SettingsAdminService.OrdersView updateOrders(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.OrdersRequest r) {
        return admin.updateOrders(p, r);
    }

    @DeleteMapping("/orders/branches/{branchId}")
    public SettingsAdminService.OrdersView removeOrdersOverride(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID branchId) {
        admin.removeOrdersOverride(p, branchId);
        return admin.orders(p, branchId);
    }

    @GetMapping("/tables")
    public SettingsAdminService.TablesView tables(@AuthenticationPrincipal UserPrincipal p, @RequestParam(required = false) UUID branchId) {
        return admin.tables(p, branchId);
    }

    @PutMapping("/tables")
    public SettingsAdminService.TablesView updateTables(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.TablesRequest r) {
        return admin.updateTables(p, r);
    }

    @DeleteMapping("/tables/branches/{branchId}")
    public SettingsAdminService.TablesView removeTablesOverride(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID branchId) {
        admin.removeTablesOverride(p, branchId);
        return admin.tables(p, branchId);
    }

    // ---------------------------------------------------------------- loyalty, HR, inventory, payroll

    @GetMapping("/loyalty")
    public SettingsAdminService.LoyaltyView loyalty(@AuthenticationPrincipal UserPrincipal p) {
        return admin.loyalty(p);
    }

    @PutMapping("/loyalty")
    public SettingsAdminService.LoyaltyView updateLoyalty(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.LoyaltyRequest r) {
        return admin.updateLoyalty(p, r);
    }

    @GetMapping("/hr")
    public SettingsAdminService.HrView hr(@AuthenticationPrincipal UserPrincipal p) {
        return admin.hr(p);
    }

    @PutMapping("/hr")
    public SettingsAdminService.HrView updateHr(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.HrRequest r) {
        return admin.updateHr(p, r);
    }

    @GetMapping("/inventory")
    public SettingsAdminService.InventoryView inventory(@AuthenticationPrincipal UserPrincipal p) {
        return admin.inventory(p);
    }

    @PutMapping("/inventory")
    public SettingsAdminService.InventoryView updateInventory(@AuthenticationPrincipal UserPrincipal p,
                                                              @Valid @RequestBody SettingsAdminService.InventoryRequest r) {
        return admin.updateInventory(p, r);
    }

    @GetMapping("/store")
    public SettingsAdminService.StoreView store(@AuthenticationPrincipal UserPrincipal p) {
        return admin.store(p);
    }

    @PutMapping("/store")
    public SettingsAdminService.StoreView updateStore(@AuthenticationPrincipal UserPrincipal p,
                                                      @Valid @RequestBody SettingsAdminService.StoreRequest r) {
        return admin.updateStore(p, r);
    }

    @GetMapping("/payroll")
    public SettingsAdminService.PayrollView payroll(@AuthenticationPrincipal UserPrincipal p) {
        return admin.payroll(p);
    }

    @PutMapping("/payroll")
    public SettingsAdminService.PayrollView updatePayroll(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.PayrollRequest r) {
        return admin.updatePayroll(p, r);
    }

    // ---------------------------------------------------------------- email

    @GetMapping("/email")
    public SettingsAdminService.EmailView email(@AuthenticationPrincipal UserPrincipal p) {
        return admin.email(p);
    }

    @PutMapping("/email")
    public SettingsAdminService.EmailView updateEmail(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody SettingsAdminService.EmailRequest r) {
        return admin.updateEmail(p, r);
    }

    @PutMapping("/email/templates/{type}")
    public SettingsAdminService.TemplateView updateTemplate(@AuthenticationPrincipal UserPrincipal p, @PathVariable String type,
                                                            @Valid @RequestBody SettingsAdminService.TemplateRequest r) {
        return admin.updateTemplate(p, type, r);
    }

    @DeleteMapping("/email/templates/{type}")
    public SettingsAdminService.TemplateView resetTemplate(@AuthenticationPrincipal UserPrincipal p, @PathVariable String type) {
        return admin.resetTemplate(p, type);
    }

    @PostMapping("/email/templates/{type}/preview")
    public TemplatedEmailService.Rendered previewTemplate(@AuthenticationPrincipal UserPrincipal p, @PathVariable String type,
                                                         @Valid @RequestBody SettingsAdminService.TemplateRequest r) {
        return admin.previewTemplate(p, type, r);
    }

    // ---------------------------------------------------------------- notifications

    @GetMapping("/notifications")
    public SettingsAdminService.NotificationsView notifications(@AuthenticationPrincipal UserPrincipal p) {
        return admin.notifications(p);
    }

    @PutMapping("/notifications")
    public SettingsAdminService.NotificationsView updateNotifications(@AuthenticationPrincipal UserPrincipal p,
                                                                      @Valid @RequestBody SettingsAdminService.NotificationsRequest r) {
        return admin.updateNotifications(p, r);
    }

    public record TestSmsRequest(@NotBlank @Pattern(regexp = "^\\+?[0-9 ]{7,20}$") String phone) {
    }

    /** Sends one SMS through the saved provider. */
    @PostMapping("/notifications/test-sms")
    public Outcome testSms(@AuthenticationPrincipal UserPrincipal p, @Valid @RequestBody TestSmsRequest r) {
        admin.requireManage(p, SettingsSection.NOTIFICATIONS);
        try {
            sms.send(r.phone().trim(), "Test message from the restaurant system. SMS settings work.");
            return new Outcome(true, "Test SMS handed to the provider for " + r.phone().trim());
        } catch (Exception ex) {
            return new Outcome(false, "Could not send: " + rootMessage(ex));
        }
    }

    // ---------------------------------------------------------------- access

    @GetMapping("/access")
    public SettingsGrantService.GrantsView access(@AuthenticationPrincipal UserPrincipal p) {
        return grants.list(p);
    }

    /**
     * Staff who can be given settings access, searched and filtered on the server, one page at a time. Search: name,
     * first/last name, employee number, e-mail, phone (the sign-in identifiers). Filters: role, account status,
     * department, whether they have settings access.
     */
    @GetMapping("/access/staff")
    public SettingsStaffDirectory.StaffPage accessStaff(@AuthenticationPrincipal UserPrincipal p,
                                                        @RequestParam(required = false) String q,
                                                        @RequestParam(required = false) com.restaurantmanager.core.common.Role role,
                                                        @RequestParam(required = false) SettingsStaffDirectory.AccountStatus status,
                                                        @RequestParam(required = false) UUID departmentId,
                                                        @RequestParam(required = false) SettingsStaffDirectory.AccessStatus access,
                                                        @RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "20") int size) {
        if (q != null && q.length() > 100) throw new com.restaurantmanager.core.common.ApiException(400, "Search is too long");
        return staffDirectory.search(p, new SettingsStaffDirectory.Filters(q, role, status, departmentId, access), page, size);
    }

    @PutMapping("/access/users/{userId}")
    public SettingsGrantService.UserGrants setAccess(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID userId,
                                                     @Valid @RequestBody SettingsGrantService.GrantRequest r) {
        return grants.set(p, userId, r);
    }

    private static String rootMessage(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : (m.length() > 200 ? m.substring(0, 200) : m);
    }
}

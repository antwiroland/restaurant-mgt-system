package com.restaurantmanager.core.common.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * At startup: refuses to run with a newly generated key when encrypted payout details already exist (they would be
 * unreadable), then encrypts payout numbers stored before encryption was introduced, or written with a previous key.
 */
@Component
public class PayoutEncryptionBackfill implements SmartInitializingSingleton {
    private static final Logger log = LoggerFactory.getLogger(PayoutEncryptionBackfill.class);
    private static final List<String> COLUMNS = List.of("bank_account_number", "momo_number");

    private final JdbcTemplate jdbc;
    private final DataEncryptor encryptor;

    public PayoutEncryptionBackfill(JdbcTemplate jdbc, DataEncryptor encryptor) {
        this.jdbc = jdbc;
        this.encryptor = encryptor;
    }

    /**
     * Runs after migrations and before the web server starts: refuses to start when stored values (payout numbers, settings credentials) were encrypted with a
     * key that is not configured (a lost key file, or a wrong DATA_ENCRYPTION_KEY), so nothing is written with the wrong key.
     */
    @Override
    public void afterSingletonsInstantiated() {
        List<String> keyIds = jdbc.queryForList("""
                SELECT DISTINCT SUBSTRING(v FROM 8 FOR 8) FROM (
                    SELECT bank_account_number AS v FROM hr_employees UNION ALL SELECT momo_number FROM hr_employees
                    UNION ALL SELECT account_number FROM hr_payout_items
                    UNION ALL SELECT password FROM settings_mail UNION ALL SELECT paystack_secret_key FROM settings_payments
                    UNION ALL SELECT expo_access_token FROM settings_notifications UNION ALL SELECT hubtel_client_secret FROM settings_notifications
                    UNION ALL SELECT arkesel_api_key FROM settings_notifications
                    UNION ALL SELECT whatsapp_access_token FROM settings_notifications) stored
                WHERE v LIKE 'enc:v1:%'""", String.class);
        List<String> unreadable = keyIds.stream().filter(id -> !encryptor.canRead(id)).toList();
        if (unreadable.isEmpty()) return;
        encryptor.discardGeneratedKey();
        throw new IllegalStateException("Payout details are encrypted with key(s) " + unreadable + " that are not configured"
                + (encryptor.keyGeneratedThisStart() ? " (no key was found, so none was kept)" : "")
                + ". Restore DATA_ENCRYPTION_KEY or the key file (or add the old key to DATA_ENCRYPTION_PREVIOUS_KEYS) and restart.");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        int changed = 0;
        for (String column : COLUMNS) {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, " + column + " AS v FROM hr_employees WHERE " + column + " IS NOT NULL");
            for (Map<String, Object> row : rows) {
                String value = (String) row.get("v");
                if (encryptor.needsReEncryption(value)) {
                    String plain = encryptor.decrypt(value);
                    jdbc.update("UPDATE hr_employees SET " + column + " = ? WHERE id = ?", encryptor.encrypt(plain), (UUID) row.get("id"));
                    changed++;
                }
            }
        }
        if (changed > 0) {
            log.info("Encrypted {} payout value(s) stored in plain text or with a previous key", changed);
        }
    }
}

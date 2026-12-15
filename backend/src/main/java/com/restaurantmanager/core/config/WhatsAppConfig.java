package com.restaurantmanager.core.config;

import com.restaurantmanager.core.notification.NotificationProps;
import com.restaurantmanager.core.notification.whatsapp.MetaWhatsAppGateway;
import com.restaurantmanager.core.notification.whatsapp.WhatsAppGateway;
import com.restaurantmanager.core.notification.whatsapp.WhatsAppService;
import com.restaurantmanager.core.settings.EffectiveSettings;
import com.restaurantmanager.core.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Configuration
@EnableConfigurationProperties(NotificationProps.class)
public class WhatsAppConfig {
    private static final Logger log = LoggerFactory.getLogger(WhatsAppConfig.class);

    @Bean(destroyMethod = "shutdown")
    public ExecutorService notificationExecutor() {
        return new ThreadPoolExecutor(2, 4, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(500),
                runnable -> {
                    Thread thread = new Thread(runnable, "notification-sender");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.DiscardOldestPolicy());
    }

    /**
     * WhatsApp through the provider chosen in Settings > Notifications (Meta Cloud API, or log only), read on every
     * message so a change applies without a restart. Delivery runs off the request thread so slow provider calls
     * never block order or payment transactions.
     */
    @Bean
    public WhatsAppGateway whatsAppGateway(NotificationProps props, SettingsService settings, ExecutorService notificationExecutor) {
        AtomicReference<Object[]> cached = new AtomicReference<>(); // {version, gateway}
        return (phone, message) -> {
            EffectiveSettings.Notifications n = settings.notifications();
            if (!"META".equals(n.whatsappProvider())) {
                log.info("WhatsApp notification (not delivered: WhatsApp is set to log only) for {}: {}", phone, message);
                return;
            }
            Object[] entry = cached.get();
            WhatsAppGateway delegate;
            if (entry != null && (long) entry[0] == n.version()) {
                delegate = (WhatsAppGateway) entry[1];
            } else {
                delegate = new MetaWhatsAppGateway(props.getWhatsapp().getApiBaseUrl(), n.whatsappAccessToken(),
                        new MetaWhatsAppGateway.Config(props.getWhatsapp().getApiVersion(), n.whatsappPhoneNumberId(),
                                n.whatsappTemplateName(), n.whatsappTemplateLanguage(), n.defaultCountryCode()));
                cached.set(new Object[]{n.version(), delegate});
            }
            WhatsAppGateway target = delegate;
            notificationExecutor.execute(() -> {
                try {
                    target.send(phone, message);
                } catch (RuntimeException ex) {
                    log.warn("WhatsApp delivery to {} failed: {}", phone, ex.getMessage());
                }
            });
        };
    }

    @Bean
    public WhatsAppService whatsAppService(WhatsAppGateway whatsAppGateway) {
        return new WhatsAppService(whatsAppGateway, error -> log.warn(error));
    }
}

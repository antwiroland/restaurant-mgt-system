package com.restaurantmanager.core.hr.payroll.disbursement;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Paystack Transfers (Ghana): transfer recipients of type {@code ghipss} (bank) or {@code mobile_money}, transfers from
 * the Paystack balance, verify by reference, and {@code transfer.*} webhooks (handled by the disbursement service).
 *
 * <p>Logging never includes account numbers or names: only paths, HTTP status codes and the provider's message.
 * Transfer OTP must be disabled on the Paystack account for API transfers (otherwise transfers stay at "otp").
 */
public class PaystackPayoutProvider implements PayoutProvider {
    private static final Logger log = LoggerFactory.getLogger(PaystackPayoutProvider.class);

    private final RestClient rest;

    public PaystackPayoutProvider(String secretKey, String baseUrl, int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        this.rest = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + secretKey)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    PaystackPayoutProvider(RestClient rest) {
        this.rest = rest;
    }

    @Override public String name() { return "paystack"; }
    @Override public boolean configured() { return true; }
    @Override public String unavailableReason() { return null; }

    @Override
    public List<Bank> banks(String currency) {
        List<Bank> out = new ArrayList<>();
        for (String type : List.of("ghipss", "mobile_money")) {
            JsonNode data = call("GET", "/bank?currency=" + currency + "&type=" + type + "&perPage=200", null).path("data");
            for (JsonNode b : data) {
                if (b.path("active").asBoolean(true)) {
                    out.add(new Bank(b.path("code").asText(), b.path("name").asText(), type));
                }
            }
        }
        return out;
    }

    @Override
    public String createRecipient(Recipient r) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", r.mobileMoney() ? "mobile_money" : "ghipss");
        body.put("name", r.accountName());
        body.put("account_number", r.accountNumber());
        body.put("bank_code", r.code());
        body.put("currency", r.currency());
        String code = call("POST", "/transferrecipient", body).path("data").path("recipient_code").asText("");
        if (code.isBlank()) throw new Unavailable("The provider did not return a recipient");
        return code;
    }

    @Override
    public TransferResult sendTransfer(String reference, BigDecimal amount, String currency, String recipientCode, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", "balance");
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact());
        body.put("currency", currency);
        body.put("recipient", recipientCode);
        body.put("reference", reference);
        body.put("reason", reason);
        JsonNode root = call("POST", "/transfer", body);
        return result(root.path("data"), root.path("message").asText(""));
    }

    @Override
    public Optional<TransferResult> verifyTransfer(String reference) {
        try {
            JsonNode root = call("GET", "/transfer/verify/" + reference, null);
            return Optional.of(result(root.path("data"), root.path("message").asText("")));
        } catch (NotFound e) {
            return Optional.empty();
        } catch (Rejected e) {
            // Paystack answers an unknown reference with 400 "Transfer not found" on some accounts.
            if (e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("not found")) return Optional.empty();
            throw new Unavailable("Could not check the transfer: " + e.getMessage());
        }
    }

    @Override
    public Optional<String> mobileMoneyCode(String network) {
        return momoCode(network);
    }

    /** Ghana Mobile Money networks as stored on payout details, to Paystack bank codes. */
    static Optional<String> momoCode(String network) {
        if (network == null) return Optional.empty();
        String n = network.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (n.startsWith("mtn")) return Optional.of("MTN");
        if (n.startsWith("telecel") || n.startsWith("vodafone")) return Optional.of("VOD");
        if (n.startsWith("airteltigo") || n.startsWith("airtel") || n.startsWith("tigo") || n.equals("at")) return Optional.of("ATL");
        return Optional.empty();
    }

    static TransferResult result(JsonNode data, String message) {
        String status = data.path("status").asText("").toLowerCase(Locale.ROOT);
        State state = switch (status) {
            case "success" -> State.SUCCESSFUL;
            case "failed", "abandoned", "rejected", "blocked" -> State.FAILED;
            case "reversed" -> State.REVERSED;
            default -> State.PROCESSING; // pending, processing, received, queued, otp
        };
        String reason = data.path("reason").asText("");
        String gateway = data.path("gateway_response").asText("");
        String text = "otp".equals(status) ? "Waiting for OTP: disable transfer OTP in the Paystack dashboard for API payouts"
                : !gateway.isBlank() ? gateway : message;
        return new TransferResult(state, status.isBlank() ? "unknown" : status, data.path("transfer_code").asText(null),
                truncate(text.isBlank() ? reason : text));
    }

    private static final class NotFound extends RuntimeException {
        NotFound() {
            super("not found");
        }
    }

    private JsonNode call(String method, String path, Object body) {
        String logPath = path.replaceAll("/transfer/verify/.*", "/transfer/verify/{ref}");
        JsonNode node;
        try {
            node = "GET".equals(method)
                    ? rest.get().uri(path).retrieve().body(JsonNode.class)
                    : rest.post().uri(path).body(body).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int code = e.getStatusCode().value();
            String message = providerMessage(e);
            log.warn("Paystack {} {} answered {}: {}", method, logPath, code, message);
            if (code == 404) throw new NotFound();
            // 4xx: the request was refused, nothing was created. 5xx / 429: outcome unknown.
            if (code >= 400 && code < 500 && code != 408 && code != 429) throw new Rejected(message);
            throw new Unavailable("Payout provider error (" + code + ")");
        } catch (RuntimeException e) {
            log.warn("Paystack {} {} failed: {}", method, logPath, e.getClass().getSimpleName());
            throw new Unavailable("Payout provider unreachable");
        }
        if (node == null || !node.path("status").asBoolean(false)) {
            String message = node == null ? "Empty response" : node.path("message").asText("Request failed");
            log.warn("Paystack {} {} refused: {}", method, logPath, message);
            throw new Rejected(truncate(message));
        }
        return node;
    }

    private static String providerMessage(RestClientResponseException e) {
        try {
            JsonNode body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(e.getResponseBodyAsString());
            return truncate(body.path("message").asText("Request refused"));
        } catch (Exception ignored) {
            return "Request refused";
        }
    }

    private static String truncate(String s) {
        return s == null ? null : s.length() > 300 ? s.substring(0, 300) : s;
    }
}

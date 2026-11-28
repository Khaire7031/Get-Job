package com.pdk.job.service.EmailService;

import java.net.URI;
import java.util.regex.Pattern;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

public final class EmailInput {
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]");
    private static final Pattern MAILBOX = Pattern.compile(
            "[A-Za-z0-9!#$%&'*+/=?^_`{|}~.-]+@[A-Za-z0-9.-]+");

    private EmailInput() {}

    public static boolean text(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit && !CONTROLS.matcher(value).find();
    }

    public static InternetAddress mailbox(String value) throws AddressException {
        if (!text(value, 254) || !MAILBOX.matcher(value).matches()) {
            throw new AddressException("Expected one bare mailbox");
        }
        InternetAddress address = new InternetAddress(value, true);
        address.validate();
        return address;
    }

    public static String url(String value) {
        if (!text(value, 2048) || value.chars().anyMatch(Character::isWhitespace)) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            if (uri.getHost() != null && uri.getRawUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid input is reported by the caller.
        }
        return null;
    }

    public static String phone(String value) {
        if (value == null || !value.matches("\\+?[0-9(). -]{7,31}")) {
            return null;
        }
        String normalized = value.replaceAll("[(). -]", "");
        return normalized.matches("\\+?[0-9]{7,15}") ? normalized : null;
    }
}

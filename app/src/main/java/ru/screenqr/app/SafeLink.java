package ru.screenqr.app;

import java.net.URI;

/** Only browser URLs. Never dispatch arbitrary QR schemes or embedded credentials. */
public final class SafeLink {
    private SafeLink() {}
    public static boolean isAllowed(String text) {
        if (text == null || text.length() > 8192) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c <= 32 || c == 127) return false;
        }
        try {
            URI uri = new URI(text);
            String scheme = uri.getScheme();
            return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().isEmpty()
                    && uri.getRawUserInfo() == null
                    && uri.getPort() >= -1 && uri.getPort() <= 65535;
        } catch (Exception ignored) { return false; }
    }
}

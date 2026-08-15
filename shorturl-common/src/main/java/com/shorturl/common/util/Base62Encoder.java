package com.shorturl.common.util;

/**
 * Base62 encoder: converts a numeric ID into a short URL-safe string.
 *
 * <p>The character set {@code [0-9a-zA-Z]} (62 characters) is URL-safe
 * without any percent-encoding. This is the standard encoding used by
 * most short URL services (TinyURL, bit.ly, etc.).</p>
 *
 * <h3>Why Base62 instead of Base64?</h3>
 * <p>Base64 includes '+' and '/' which require percent-encoding in URLs,
 * making short URLs longer and uglier. Base62 uses only alphanumeric
 * characters, producing clean URLs like {@code http://short.url/a1B2c3}.</p>
 *
 * <h3>Capacity</h3>
 * <p>A 7-character Base62 string can represent 62^7 ≈ 3.5 trillion IDs,
 * far more than any realistic short URL service needs.</p>
 *
 * @see <a href="https://en.wikipedia.org/wiki/Base62">Base62 on Wikipedia</a>
 */
public final class Base62Encoder {

    private static final String CHARS =
            "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private static final int BASE = CHARS.length();

    private Base62Encoder() {
        // Utility class — prevent instantiation
    }

    /**
     * Encode a positive integer ID to a Base62 string.
     *
     * @param id positive integer (typically from ID generator)
     * @return Base62-encoded string, never null
     * @throws IllegalArgumentException if id is negative
     */
    public static String encode(long id) {
        if (id < 0) {
            throw new IllegalArgumentException("ID must be non-negative, got: " + id);
        }
        if (id == 0) {
            return String.valueOf(CHARS.charAt(0));
        }

        StringBuilder sb = new StringBuilder();
        long remaining = id;
        //数字ID转Base62
        while (remaining > 0) {
            sb.append(CHARS.charAt((int) (remaining % BASE)));
            remaining /= BASE;
        }
        return sb.reverse().toString();
    }

    /**
     * Check if a string is a valid Base62-encoded short code.
     */
    public static boolean isValid(String code) {
        if (code == null || code.isEmpty()) {
            return false;
        }
        for (char c : code.toCharArray()) {
            if (CHARS.indexOf(c) == -1) {
                return false;
            }
        }
        return true;
    }
}

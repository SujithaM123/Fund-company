package com.dtcc.intern.demo.repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/** Primary-key generation that always fits the VARCHAR(30) key columns (outbox_id, position_id, history_id, recon_id). */
public final class Ids {

    static final int MAX = 30;

    private Ids() {
    }

    /** Random unique id: prefix + UUID hex, truncated to 30 characters. */
    public static String newId(String prefix) {
        String hex = UUID.randomUUID().toString().replace("-", "");
        return prefix + hex.substring(0, MAX - prefix.length());
    }

    /**
     * Deterministic id for the same prefix+key. The readable form prefix+key is used when it fits
     * in 30 characters, otherwise a SHA-256 digest of the key replaces the key, so the result is
     * always stable, never truncated ambiguously and never longer than the column.
     */
    public static String stableId(String prefix, String key) {
        String readable = prefix + key;
        if (readable.length() <= MAX) {
            return readable;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return prefix + HexFormat.of().formatHex(digest).substring(0, MAX - prefix.length());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

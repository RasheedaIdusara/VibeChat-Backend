package service;

import entity.AuthToken;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

import org.hibernate.Session;
import org.hibernate.Transaction;

import util.HibernateUtil;

public class AuthTokenService {

    private static final SecureRandom RANDOM =
            new SecureRandom();

    // Token expiration - 7 days

    private static final long TOKEN_EXPIRATION =
            7 * 24 * 60 * 60 * 1000L;

    // ================= GENERATE TOKEN =================

    private String generateToken() {

        byte[] bytes = new byte[32];

        RANDOM.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    // ================= HASH TOKEN =================

    private String hashToken(String token) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
            );

            StringBuilder hex = new StringBuilder();

            for (byte b : hash) {

                hex.append(
                        String.format("%02x", b & 0xff)
                );
            }

            return hex.toString();

        } catch (NoSuchAlgorithmException e) {

            throw new IllegalStateException(
                    "Unable to hash token", e
            );
        }
    }

    // ================= CREATE TOKEN =================

    public String createToken(int userId) {

        String token = generateToken();

        String tokenHash = hashToken(token);

        long now = System.currentTimeMillis();

        AuthToken authToken = new AuthToken(
                tokenHash,
                userId,
                now,
                now + TOKEN_EXPIRATION
        );

        Session s = null;
        Transaction tr = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            tr = s.beginTransaction();

            s.save(authToken);

            tr.commit();

            return token;

        } catch (RuntimeException e) {

            if (tr != null && tr.isActive()) {
                tr.rollback();
            }

            throw e;

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }
        }
    }

    // ================= VALIDATE TOKEN =================

    public Integer validateToken(String token) {

        if (token == null ||
                !token.matches("[A-Za-z0-9_-]{43}")) {

            return null;
        }

        Session s = null;

        try {

            String tokenHash = hashToken(token);

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            AuthToken authToken = (AuthToken) s.get(
                    AuthToken.class,
                    tokenHash
            );

            if (authToken == null) {
                return null;
            }

            if (System.currentTimeMillis()
                    >= authToken.getExpiresAt()) {

                return null;
            }

            return authToken.getUserId();

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }
        }
    }

    // ================= REVOKE TOKEN =================

    public void revokeToken(String token) {

        if (token == null ||
                !token.matches("[A-Za-z0-9_-]{43}")) {

            return;
        }

        Session s = null;
        Transaction tr = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            tr = s.beginTransaction();

            AuthToken authToken = (AuthToken) s.get(
                    AuthToken.class,
                    hashToken(token)
            );

            if (authToken != null) {

                s.delete(authToken);
            }

            tr.commit();

        } catch (RuntimeException e) {

            if (tr != null && tr.isActive()) {
                tr.rollback();
            }

            throw e;

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }
        }
    }
}
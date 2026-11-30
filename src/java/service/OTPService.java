package service;

import entity.User;
import entity.VerificationCode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.hibernate.LockMode;
import org.hibernate.Session;
import org.hibernate.Transaction;

import util.HibernateUtil;

public class OTPService {

    private static final SecureRandom RANDOM
            = new SecureRandom();

    private static final long OTP_EXPIRATION
            = 5 * 60 * 1000L;

    private static final long RESEND_COOLDOWN
            = 60 * 1000L;

    private static final long REQUEST_WINDOW
            = 60 * 60 * 1000L;

    private static final int MAX_ATTEMPTS = 5;

    private static final int MAX_REQUESTS = 5;

    // ================= GENERATE OTP =================
    private String generateOTP() {

        int number = RANDOM.nextInt(1000000);

        return String.format(Locale.ROOT, "%06d", number);
    }

    // ================= HASH OTP =================
    private String hashOTP(int userId, String otp) {

        try {

            String secret
                    = System.getenv("VIBECHAT_OTP_SECRET");

            if (secret == null || secret.trim().isEmpty()) {
                throw new IllegalStateException(
                        "OTP secret is not configured"
                );
            }

            byte[] key
                    = Base64.getDecoder().decode(secret);

            if (key.length < 32) {
                throw new IllegalStateException(
                        "OTP secret must be at least 32 bytes"
                );
            }

            Mac mac = Mac.getInstance("HmacSHA256");

            SecretKeySpec secretKey
                    = new SecretKeySpec(key, "HmacSHA256");

            mac.init(secretKey);

            String value = userId + ":" + otp;

            byte[] hash = mac.doFinal(
                    value.getBytes(StandardCharsets.UTF_8)
            );

            return Base64.getEncoder().encodeToString(hash);

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Unable to hash OTP", e
            );

        }
    }

    // ================= CREATE OTP =================
    public String createOTP(int userId) {

        Session s = null;
        Transaction tr = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            tr = s.beginTransaction();

            // Lock user record to prevent concurrent requests
            User user = (User) s.get(
                    User.class,
                    userId,
                    LockMode.PESSIMISTIC_WRITE
            );

            if (user == null) {
                throw new IllegalArgumentException(
                        "User not found"
                );
            }

            long now = System.currentTimeMillis();

            VerificationCode record
                    = (VerificationCode) s.get(
                            VerificationCode.class,
                            userId
                    );

            boolean isNew = record == null;

            if (isNew) {

                record = new VerificationCode(userId);

                record.setWindowStart(now);
                record.setRequestCount(0);

            } else {

                // Check resend cooldown
                if (now - record.getCreatedAt() < RESEND_COOLDOWN) {

                    throw new RateLimitException(
                            "Please wait before requesting another OTP"
                    );
                }

                // Reset hourly request window
                if (now - record.getWindowStart()
                        >= REQUEST_WINDOW) {

                    record.setWindowStart(now);
                    record.setRequestCount(0);
                }
            }

            // Check maximum requests
            if (record.getRequestCount() >= MAX_REQUESTS) {

                throw new RateLimitException(
                        "Too many OTP requests. Try again later."
                );
            }

            // Generate and hash OTP
            String otp = generateOTP();

            record.setOtpHash(hashOTP(userId, otp));

            record.setCreatedAt(now);

            record.setExpiresAt(now + OTP_EXPIRATION);

            record.setAttempts(0);

            record.setUsed(false);

            record.setRequestCount(
                    record.getRequestCount() + 1
            );

            // Save new record
            // Existing records are updated by Hibernate
            if (isNew) {
                s.save(record);
            }

            tr.commit();

            // Return ONLY to the internal SMS service/controller.
            // Never include this OTP in a public API response.
            return otp;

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

    // ================= VERIFY OTP =================
    public boolean verifyOTP(int userId, String otp) {

        // Validate OTP format
        if (otp == null || !otp.matches("[0-9]{6}")) {
            return false;
        }

        Session s = null;
        Transaction tr = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            tr = s.beginTransaction();

            User user = (User) s.get(
                    User.class,
                    userId,
                    LockMode.PESSIMISTIC_WRITE
            );

            if (user == null) {
                tr.commit();
                return false;
            }

            VerificationCode record
                    = (VerificationCode) s.get(
                            VerificationCode.class,
                            userId
                    );

            long now = System.currentTimeMillis();

            // OTP record not found
            if (record == null) {
                tr.commit();
                return false;
            }

            // Already used, expired or maximum attempts reached
            if (record.isUsed()
                    || now >= record.getExpiresAt()
                    || record.getAttempts() >= MAX_ATTEMPTS) {

                tr.commit();
                return false;
            }

            // Hash the entered OTP
            String enteredHash = hashOTP(userId, otp);

            boolean matches = MessageDigest.isEqual(
                    enteredHash.getBytes(StandardCharsets.UTF_8),
                    record.getOtpHash().getBytes(StandardCharsets.UTF_8)
            );

            // Record verification attempt
            record.setAttempts(
                    record.getAttempts() + 1
            );

            if (matches) {

                // Prevent OTP reuse
                record.setUsed(true);
            }

            tr.commit();

            return matches;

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

    public static class RateLimitException extends RuntimeException {

        public RateLimitException(String message) {
            super(message);
        }
    }
}

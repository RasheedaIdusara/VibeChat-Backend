package controller;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import entity.User;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.hibernate.Criteria;
import org.hibernate.Session;
import org.hibernate.criterion.Projections;
import org.hibernate.criterion.Restrictions;

import service.OTPService;
import service.AuthTokenService;

import util.HibernateUtil;

@WebServlet(
        name = "VerifyOTPController",
        urlPatterns = {"/VerifyOTPController"}
)
public class VerifyOTPController extends HttpServlet {

    private final Gson gson = new Gson();

    private final OTPService otpService =
            new OTPService();

    private final AuthTokenService authTokenService =
            new AuthTokenService();

    @Override
    protected void doPost(
            HttpServletRequest request,
            HttpServletResponse response
    ) throws ServletException, IOException {

        request.setCharacterEncoding("UTF-8");

        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");

        JsonObject responseObject = new JsonObject();

        responseObject.addProperty("status", false);

        String countryCode =
                request.getParameter("countryCode");

        String contactNo =
                request.getParameter("contactNo");

        String otp =
                request.getParameter("otp");

        try {

            // ================= VALIDATION =================

            if (countryCode == null ||
                    !countryCode.matches("\\+[1-9][0-9]{0,2}")) {

                responseObject.addProperty(
                        "message",
                        "Invalid country code"
                );

            } else if (contactNo == null ||
                    !contactNo.matches("[0-9]{4,14}") ||
                    countryCode.length() - 1
                    + contactNo.length() > 15) {

                responseObject.addProperty(
                        "message",
                        "Invalid contact number"
                );

            } else if (otp == null ||
                    !otp.matches("[0-9]{6}")) {

                responseObject.addProperty(
                        "message",
                        "Enter a valid six-digit OTP"
                );

            } else if (!"true".equalsIgnoreCase(
                    System.getenv("VIBECHAT_OTP_DEV_MODE"))) {

                response.setStatus(
                        HttpServletResponse.SC_SERVICE_UNAVAILABLE
                );

                responseObject.addProperty(
                        "message",
                        "Verification service is unavailable"
                );

            } else {

                // ================= FIND USER =================

                Integer userId = findUserId(
                        countryCode,
                        contactNo
                );

                // ================= VERIFY OTP =================

                if (userId == null ||
                        !otpService.verifyOTP(userId, otp)) {

                    responseObject.addProperty(
                            "message",
                            "Invalid or expired verification code"
                    );

                } else {

                    // ================= CREATE AUTH TOKEN =================

                    String token =
                            authTokenService.createToken(userId);

                    responseObject.addProperty(
                            "status", true
                    );

                    responseObject.addProperty(
                            "message",
                            "Sign in successful"
                    );

                    responseObject.addProperty(
                            "userId",
                            userId
                    );

                    responseObject.addProperty(
                            "token",
                            token
                    );
                }
            }

        } catch (Exception e) {

            log("OTP verification failed", e);

            response.setStatus(
                    HttpServletResponse.SC_INTERNAL_SERVER_ERROR
            );

            responseObject.addProperty("status", false);

            responseObject.addProperty(
                    "message",
                    "Unable to verify code"
            );
        }

        response.getWriter().write(
                gson.toJson(responseObject)
        );
    }

    // ================= FIND USER ID =================

    private Integer findUserId(
            String countryCode,
            String contactNo
    ) {

        Session s = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            Criteria c1 = s.createCriteria(User.class);

            c1.add(
                    Restrictions.eq(
                            "countryCode",
                            countryCode
                    )
            );

            c1.add(
                    Restrictions.eq(
                            "contactNo",
                            contactNo
                    )
            );

            c1.setProjection(Projections.id());

            c1.setMaxResults(1);

            Number id = (Number) c1.uniqueResult();

            return id == null ? null : id.intValue();

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }
        }
    }
}
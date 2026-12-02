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
import util.HibernateUtil;

@WebServlet(
        name = "SignInController",
        urlPatterns = {"/SignInController"}
)
public class SignInController extends HttpServlet {

    private final Gson gson = new Gson();

    private final OTPService otpService = new OTPService();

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

        String countryCode = request.getParameter("countryCode");
        String contactNo = request.getParameter("contactNo");

        try {

            // ================= VALIDATION =================
            if (isEmpty(countryCode)) {

                responseObject.addProperty(
                        "message", "Country code is required"
                );

            } else if (isEmpty(contactNo)) {

                responseObject.addProperty(
                        "message", "Contact number is required"
                );

            } else if (!countryCode.matches("\\+[1-9][0-9]{0,2}")) {

                responseObject.addProperty(
                        "message", "Invalid country code"
                );

            } else if (!contactNo.matches("[0-9]{4,14}")
                    || countryCode.length() - 1
                    + contactNo.length() > 15) {

                responseObject.addProperty(
                        "message", "Invalid contact number"
                );

            } else if (!"true".equalsIgnoreCase(
                    System.getenv("VIBECHAT_OTP_DEV_MODE"))) {

                // SMS delivery is not implemented yet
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

                if (userId != null) {

                    // ================= GENERATE OTP =================
                    String otp = otpService.createOTP(userId);

                    // DEVELOPMENT ONLY
                    // Set a debugger breakpoint on the next line
                    // and inspect the local otp variable.
                    log("Development OTP generated. SMS not sent.");

                    // Local development testing only
                    if ("true".equalsIgnoreCase(
                            System.getenv("VIBECHAT_OTP_DEV_MODE"))) {

                        System.out.println("DEV OTP: " + otp);
                    }

                    // TODO: Integrate SMS delivery service
                }

                // Generic response to avoid exposing
                // whether a phone number is registered
                setAcceptedResponse(responseObject);
            }

        } catch (OTPService.RateLimitException e) {

            // Do not reveal account existence through rate-limit errors
            setAcceptedResponse(responseObject);

        } catch (Exception e) {

            log("Sign in request failed", e);

            response.setStatus(
                    HttpServletResponse.SC_INTERNAL_SERVER_ERROR
            );

            responseObject.addProperty("status", false);

            responseObject.addProperty(
                    "message",
                    "Unable to process verification request"
            );
        }

        response.getWriter().write(
                gson.toJson(responseObject)
        );
    }

    // ================= FIND REGISTERED USER =================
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
                    Restrictions.eq("countryCode", countryCode)
            );

            c1.add(
                    Restrictions.eq("contactNo", contactNo)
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

    // ================= GENERIC RESPONSE =================
    private void setAcceptedResponse(JsonObject responseObject) {

        responseObject.addProperty("status", true);

        responseObject.addProperty(
                "message",
                "Verification request accepted"
        );
    }

    // ================= NULL VALIDATION =================
    private boolean isEmpty(String value) {

        return value == null || value.trim().isEmpty();
    }
}

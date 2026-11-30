package controller;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import entity.User;
import java.io.IOException;
import java.util.Date;
import javax.servlet.ServletException;
import javax.servlet.annotation.MultipartConfig;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.hibernate.Criteria;
import org.hibernate.Session;
import org.hibernate.Transaction;
import org.hibernate.criterion.Restrictions;
import org.hibernate.exception.ConstraintViolationException;
import util.HibernateUtil;

@MultipartConfig
@WebServlet(
        name = "UserController",
        urlPatterns = {"/UserController"}
)
public class UserController extends HttpServlet {

    private final Gson gson = new Gson();

    @Override
    protected void doPost(
            HttpServletRequest request,
            HttpServletResponse response
    ) throws ServletException, IOException {

        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");

        request.setCharacterEncoding("UTF-8");

        JsonObject responseObject = new JsonObject();
        responseObject.addProperty("status", false);

        Session s = null;
        Transaction tr = null;

        try {

            // Get registration data

            String firstName = request.getParameter("firstName");
            String lastName = request.getParameter("lastName");
            String countryCode = request.getParameter("countryCode");
            String contactNo = request.getParameter("contactNo");

            // ================= VALIDATION =================

            if (isEmpty(firstName)) {

                responseObject.addProperty(
                        "message", "First name is required"
                );

            } else if (isEmpty(lastName)) {

                responseObject.addProperty(
                        "message", "Last name is required"
                );

            } else if (isEmpty(countryCode)) {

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

            } else {

                // ================= DATABASE =================

                s = HibernateUtil
                        .getSessionFactory()
                        .openSession();

                tr = s.beginTransaction();

                // Check existing user

                Criteria c1 = s.createCriteria(User.class);

                c1.add(
                        Restrictions.eq(
                                "countryCode", countryCode
                        )
                );

                c1.add(
                        Restrictions.eq(
                                "contactNo", contactNo
                        )
                );

                c1.setMaxResults(1);

                User existingUser = (User) c1.uniqueResult();

                if (existingUser != null) {

                    responseObject.addProperty(
                            "message",
                            "This contact number already exists!"
                    );

                    tr.commit();

                } else {

                    // ================= CREATE USER =================

                    User user = new User(
                            firstName.trim(),
                            lastName.trim(),
                            countryCode,
                            contactNo
                    );

                    Date now = new Date();

                    user.setCreatedAt(now);
                    user.setUpdatedAt(now);

                    int id = (int) s.save(user);

                    tr.commit();

                    // ================= SUCCESS RESPONSE =================

                    responseObject.addProperty("status", true);

                    responseObject.addProperty(
                            "message",
                            "Account created successfully"
                    );

                    responseObject.addProperty("userId", id);

                }
            }

        } catch (ConstraintViolationException e) {

            if (tr != null && tr.isActive()) {
                tr.rollback();
            }

            responseObject.addProperty("status", false);

            responseObject.addProperty(
                    "message",
                    "Account could not be created. Check your contact number."
            );

            log("Database constraint violation", e);

        } catch (Exception e) {

            if (tr != null && tr.isActive()) {
                tr.rollback();
            }

            log("Account creation failed", e);

            response.setStatus(
                    HttpServletResponse.SC_INTERNAL_SERVER_ERROR
            );

            responseObject.addProperty("status", false);

            responseObject.addProperty(
                    "message",
                    "Unable to create account"
            );

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }

        }

        response.getWriter().write(
                gson.toJson(responseObject)
        );
    }

    // ================= NULL VALIDATION =================

    private boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
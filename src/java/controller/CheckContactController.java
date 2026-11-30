package controller;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import entity.User;
import java.io.IOException;
import java.io.PrintWriter;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.hibernate.Criteria;
import org.hibernate.Session;
import org.hibernate.criterion.Restrictions;
import util.HibernateUtil;

@WebServlet(name = "CheckContactController", urlPatterns = {"/CheckContactController"})
public class CheckContactController extends HttpServlet {

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        
        String countryCode = request.getParameter("countryCode");
        String contactNo = request.getParameter("contactNo");

        Gson gson = new Gson();

        JsonObject responseObject = new JsonObject();

        responseObject.addProperty("status", false);

        Session s = null;

        try {

            // Country code validation

            if (countryCode == null || countryCode.trim().isEmpty()) {

                responseObject.addProperty(
                        "message",
                        "Country code is required"
                );

            // Contact number validation

            } else if (contactNo == null || contactNo.trim().isEmpty()) {

                responseObject.addProperty(
                        "message",
                        "Contact number is required"
                );

            } else if (!countryCode.matches("\\+[1-9][0-9]{0,2}")) {

                responseObject.addProperty(
                        "message",
                        "Invalid country code"
                );

            } else if (!contactNo.matches("[0-9]{4,14}")
                    || countryCode.length() - 1 + contactNo.length() > 15) {

                responseObject.addProperty(
                        "message",
                        "Invalid contact number"
                );

            } else {

                // Open Hibernate session

                s = HibernateUtil.getSessionFactory().openSession();

                // Search user

                Criteria c1 = s.createCriteria(User.class);

                c1.add(
                    Restrictions.eq("countryCode", countryCode)
                );

                c1.add(
                    Restrictions.eq("contactNo", contactNo)
                );

                c1.setMaxResults(1);

                User user = (User) c1.uniqueResult();

                responseObject.addProperty("status", true);

                if (user != null) {

                    responseObject.addProperty("exists", true);

                    responseObject.addProperty(
                            "message",
                            "This contact number already exists!"
                    );

                } else {

                    responseObject.addProperty("exists", false);

                    responseObject.addProperty(
                            "message",
                            "Phone number is available"
                    );

                }
            }

        } catch (Exception e) {

            log("Contact checking failed", e);

            response.setStatus(
                HttpServletResponse.SC_INTERNAL_SERVER_ERROR
            );

            responseObject.addProperty("status", false);

            responseObject.addProperty(
                    "message",
                    "Something went wrong"
            );

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }

        }

        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");

        response.getWriter().write(
                gson.toJson(responseObject)
        );

    }
    
    

}

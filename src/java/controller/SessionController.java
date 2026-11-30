package controller;

import com.google.gson.JsonObject;
import java.io.IOException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import service.AuthTokenService;

@WebServlet("/SessionController")
public class SessionController extends HttpServlet {

    private final AuthTokenService authService =
            new AuthTokenService();

    private String getToken(HttpServletRequest request) {

        String header = request.getHeader("Authorization");

        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }

        return header.substring(7);
    }

    // ================= VALIDATE SESSION =================

    @Override
    protected void doGet(
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {

        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");

        JsonObject json = new JsonObject();

        try {

            Integer userId = authService.validateToken(
                    getToken(request)
            );

            if (userId == null) {

                response.setStatus(401);
                json.addProperty("status", false);

            } else {

                json.addProperty("status", true);
                json.addProperty("userId", userId);
            }

        } catch (Exception e) {

            log("Session validation failed", e);

            response.setStatus(500);
            json.addProperty("status", false);
        }

        response.getWriter().write(json.toString());
    }

    // ================= LOGOUT =================

    @Override
    protected void doDelete(
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {

        response.setHeader("Cache-Control", "no-store");

        try {

            authService.revokeToken(getToken(request));

            response.setStatus(204);

        } catch (Exception e) {

            log("Session revocation failed", e);

            response.setStatus(500);
        }
    }
}
package controller;

import java.io.IOException;
import java.io.PrintWriter;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.hibernate.SessionFactory;
import util.HibernateUtil;

/**
 *
 * @author HP
 */
@WebServlet(name = "TestServelet", urlPatterns = {"/TestServelet"})
public class TestServelet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        SessionFactory sf = HibernateUtil.getSessionFactory();
    }
}

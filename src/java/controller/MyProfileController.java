package controller;

import com.google.gson.JsonObject;
import entity.User;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.servlet.ServletException;
import javax.servlet.annotation.MultipartConfig;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.Part;
import org.hibernate.Session;
import org.hibernate.Transaction;
import service.AuthTokenService;
import util.HibernateUtil;

@WebServlet("/MyProfileController/*")
@MultipartConfig(maxFileSize = 5 * 1024 * 1024L,
        maxRequestSize = 6 * 1024 * 1024L, fileSizeThreshold = 0)
public class MyProfileController extends HttpServlet {
    private static final long MAX_BYTES = 5 * 1024 * 1024L;
    private static final int MAX_DIMENSION = 4096;
    private final AuthTokenService auth = new AuthTokenService();

    private Integer currentUser(HttpServletRequest req) {
        String header = req.getHeader("Authorization");
        return header != null && header.startsWith("Bearer ")
                ? auth.validateToken(header.substring(7)) : null;
    }

    private Path storedPhoto(int id) {
        String directory = System.getenv("VIBECHAT_PROFILE_DIR");
        Path root = directory == null || directory.trim().isEmpty()
                ? Paths.get(System.getProperty("user.home"), ".vibechat", "profile-images")
                : Paths.get(directory);
        return root.resolve(Integer.toString(id)).resolve("profile1.png");
    }

    // Read existing deployed images as a fallback. New uploads are outside the WAR.
    private Path findPhoto(int id) {
        Path photo = storedPhoto(id);
        if (Files.isRegularFile(photo)) return photo;
        String legacy = getServletContext().getRealPath(
                "/profile-images/" + id + "/profile1.png");
        if (legacy != null && Files.isRegularFile(Paths.get(legacy))) {
            return Paths.get(legacy);
        }
        return null;
    }

    private String imageType(Path file) throws IOException {
        byte[] b = new byte[12];
        int count = 0;
        try (InputStream in = Files.newInputStream(file)) {
            while (count < b.length) {
                int n = in.read(b, count, b.length - count);
                if (n < 0) break;
                count += n;
            }
        }
        if (count >= 8 && (b[0] & 255) == 137 && b[1] == 80 && b[2] == 78
                && b[3] == 71 && b[4] == 13 && b[5] == 10 && b[6] == 26 && b[7] == 10) return "image/png";
        if (count >= 3 && (b[0] & 255) == 255 && (b[1] & 255) == 216
                && (b[2] & 255) == 255) return "image/jpeg";
        if (count >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private void json(HttpServletResponse res, int code, JsonObject body) throws IOException {
        res.setStatus(code);
        res.setCharacterEncoding("UTF-8");
        res.setContentType("application/json");
        res.setHeader("Cache-Control", "no-store");
        res.getWriter().write(body.toString());
    }

    private void error(HttpServletResponse res, int code, String message) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("status", false);
        body.addProperty("message", message);
        json(res, code, body);
    }

    private JsonObject profile(int id) throws IOException {
        Session s = HibernateUtil.getSessionFactory().openSession();
        try {
            User user = (User) s.get(User.class, id);
            if (user == null) return null;
            JsonObject data = new JsonObject();
            data.addProperty("id", user.getId());
            data.addProperty("firstName", user.getFirstName());
            data.addProperty("lastName", user.getLastName());
            data.addProperty("countryCode", user.getCountryCode());
            data.addProperty("contactNo", user.getContactNo());
            Path photo = findPhoto(id);
            boolean hasPhoto = photo != null && imageType(photo) != null;
            data.addProperty("hasPhoto", hasPhoto);
            data.addProperty("photoVersion", hasPhoto
                    ? Files.getLastModifiedTime(photo).toMillis() + "-" + Files.size(photo) : "");
            JsonObject result = new JsonObject();
            result.addProperty("status", true);
            result.add("profile", data);
            return result;
        } finally {
            s.close();
        }
    }

    private void sendProfile(HttpServletResponse res, int id) throws IOException {
        JsonObject data = profile(id);
        if (data == null) error(res, 404, "Profile not found.");
        else json(res, 200, data);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Integer id = currentUser(req);
            if (id == null || id <= 0) { error(res, 401, "Please sign in again."); return; }
            String path = req.getPathInfo();
            if (path == null || "/".equals(path)) {
                sendProfile(res, id);
            } else if ("/photo".equals(path)) {
                Path photo = findPhoto(id);
                String type = photo == null ? null : imageType(photo);
                if (type == null) { error(res, 404, "Profile photo not found."); return; }
                res.setHeader("Cache-Control", "private, no-store");
                res.setHeader("X-Content-Type-Options", "nosniff");
                res.setContentType(type);
                Files.copy(photo, res.getOutputStream());
            } else error(res, 404, "Not found.");
        } catch (Exception e) {
            log("Profile read failed", e);
            if (!res.isCommitted()) error(res, 500, "Unable to load profile.");
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
        req.setCharacterEncoding("UTF-8");
        try {
            Integer id = currentUser(req);
            if (id == null || id <= 0) { error(res, 401, "Please sign in again."); return; }
            String path = req.getPathInfo();
            if ("/name".equals(path)) {
                String first = cleanName(req.getParameter("firstName"));
                String last = cleanName(req.getParameter("lastName"));
                if (first == null || last == null) {
                    error(res, 400, "Enter both names (1-45 characters each)."); return;
                }
                if (!updateName(id, first, last)) { error(res, 404, "Profile not found."); return; }
                sendProfile(res, id);
            } else if ("/photo".equals(path)) {
                if (profile(id) == null) { error(res, 404, "Profile not found."); return; }
                Part part;
                try { part = req.getPart("profileImage"); }
                catch (IllegalStateException e) { error(res, 413, "Photo must be 5 MB or smaller."); return; }
                catch (ServletException e) { error(res, 400, "Invalid image upload."); return; }
                if (part == null || part.getSize() <= 0 || part.getSize() > MAX_BYTES) {
                    error(res, 400, "Choose a PNG or JPEG photo up to 5 MB."); return;
                }
                BufferedImage image;
                try { image = decodePhoto(part); }
                catch (IOException | IllegalArgumentException e) {
                    error(res, 400, "Choose a valid PNG or JPEG photo up to 4096 pixels per side."); return;
                }
                savePhoto(id, image);
                sendProfile(res, id);
            } else error(res, 404, "Not found.");
        } catch (Exception e) {
            log("Profile update failed", e);
            if (!res.isCommitted()) error(res, 500, "Unable to update profile.");
        }
    }

    private String cleanName(String input) {
        if (input == null) return null;
        String value = input.trim();
        return value.isEmpty() || value.length() > 45 || value.matches("(?s).*\\p{Cntrl}.*")
                ? null : value;
    }

    private boolean updateName(int id, String first, String last) {
        Session s = HibernateUtil.getSessionFactory().openSession();
        Transaction tr = null;
        try {
            tr = s.beginTransaction();
            User user = (User) s.get(User.class, id, org.hibernate.LockMode.PESSIMISTIC_WRITE);
            if (user == null) { tr.commit(); return false; }
            user.setFirstName(first);
            user.setLastName(last);
            tr.commit();
            return true;
        } catch (RuntimeException e) {
            if (tr != null && tr.isActive()) tr.rollback();
            throw e;
        } finally { s.close(); }
    }

    private BufferedImage decodePhoto(Part part) throws IOException {
        try (InputStream in = part.getInputStream();
                ImageInputStream stream = ImageIO.createImageInputStream(in)) {
            if (stream == null) throw new IOException("Invalid image");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Unsupported image");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                String format = reader.getFormatName();
                if (!"png".equalsIgnoreCase(format) && !"jpeg".equalsIgnoreCase(format)
                        && !"jpg".equalsIgnoreCase(format)) throw new IOException("Unsupported image");
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION)
                    throw new IOException("Invalid dimensions");
                BufferedImage original = reader.read(0);
                if (original == null) throw new IOException("Invalid image");
                double scale = Math.min(1.0, 1024.0 / Math.max(width, height));
                BufferedImage resized = new BufferedImage(Math.max(1, (int)(width * scale)),
                        Math.max(1, (int)(height * scale)), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = resized.createGraphics();
                try { g.drawImage(original, 0, 0, resized.getWidth(), resized.getHeight(), null); }
                finally { g.dispose(); }
                return resized;
            } finally { reader.dispose(); }
        }
    }

    private void savePhoto(int id, BufferedImage image) throws IOException {
        Path destination = storedPhoto(id);
        Files.createDirectories(destination.getParent());
        Path temp = Files.createTempFile(destination.getParent(), "photo-", ".png");
        try {
            if (!ImageIO.write(image, "png", temp.toFile())) throw new IOException("Cannot encode image");
            try {
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }
}

package socket;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import entity.Chat;
import entity.Status;
import entity.User;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.websocket.CloseReason;
import javax.websocket.OnClose;
import javax.websocket.OnError;
import javax.websocket.OnMessage;
import javax.websocket.OnOpen;
import javax.websocket.Session;
import javax.websocket.server.ServerEndpoint;

import service.AuthTokenService;

@ServerEndpoint(value = "/chat")
public class ChatEndPoint {

    private static final Gson GSON = new Gson();

    private final AuthTokenService authService
            = new AuthTokenService();

    private int userId = 0;

    private String authToken;

    // Track the current connection for each user
    private static final Map<Integer, Session> ACTIVE
            = new HashMap<>();

    private static final Object REGISTRY_LOCK
            = new Object();

    // ================= ON OPEN =================
    @OnOpen
    public void onOpen(Session session) {

        // Allow 10 seconds of inactivity before authentication
        session.setMaxIdleTimeout(10000);

        session.setMaxTextMessageBufferSize(65536);

        System.out.println(
                "WebSocket waiting for authentication"
        );
    }

    // ================= AUTHENTICATION =================
    private void authenticate(
            Map<String, Object> map,
            Session session
    ) throws IOException {

        String token = getString(map.get("token"));

        Integer verifiedUserId
                = authService.validateToken(token);

        // Validate authentication token
        if (verifiedUserId == null || verifiedUserId <= 0) {

            session.close(new CloseReason(
                    CloseReason.CloseCodes.VIOLATED_POLICY,
                    "Authentication failed"
            ));

            return;
        }

        Session previousSession = null;

        try {

            synchronized (session) {

                synchronized (REGISTRY_LOCK) {

                    UserService.updateLogInStatus(verifiedUserId);

                    this.userId = verifiedUserId;
                    this.authToken = token;

                    previousSession = ACTIVE.get(userId);

                    ChatService.register(
                            userId,
                            session,
                            token
                    );

                    ACTIVE.put(userId, session);
                }

                session.setMaxIdleTimeout(0);

                // Send authentication success only once
                JsonObject response = new JsonObject();

                response.addProperty("type", "auth_success");
                response.addProperty("status", true);
                response.addProperty("userId", userId);

                session.getBasicRemote().sendText(
                        GSON.toJson(response)
                );
            }

        } finally {

            // Close previous connection outside registry lock
            if (previousSession != null
                    && previousSession != session) {

                closeSession(
                        previousSession,
                        CloseReason.CloseCodes.NORMAL_CLOSURE,
                        "Replaced by a new connection"
                );
            }
        }

        System.out.println(
                "WebSocket authenticated: " + userId
        );
    }

    // ================= ON MESSAGE =================
    @OnMessage
    public void onMessage(
            String message,
            Session session
    ) {

        try {

            Map<String, Object> map
                    = GSON.fromJson(message, Map.class);

            if (map == null) {
                return;
            }

            String type = getString(map.get("type"));

            // ================= CHECK AUTHENTICATION =================
            if (userId == 0) {

                if ("authenticate".equals(type)) {

                    authenticate(map, session);

                } else {

                    session.close(new CloseReason(
                            CloseReason.CloseCodes.VIOLATED_POLICY,
                            "Authentication required"
                    ));
                }

                return;
            }

            // Check whether this is the current socket
            boolean isCurrentSession;

            synchronized (REGISTRY_LOCK) {
                isCurrentSession = ACTIVE.get(userId) == session;
            }

            if (!isCurrentSession) {

                closeSession(
                        session,
                        CloseReason.CloseCodes.VIOLATED_POLICY,
                        "Inactive connection"
                );

                return;
            }

            // Validate token before processing requests
            Integer verifiedUserId
                    = authService.validateToken(authToken);

            if (verifiedUserId == null
                    || verifiedUserId.intValue() != userId) {

                session.close(new CloseReason(
                        CloseReason.CloseCodes.VIOLATED_POLICY,
                        "Session expired"
                ));

                return;
            }

            if (type == null) {
                return;
            }

            // ================= MESSAGE HANDLING =================
            switch (type) {

                // ================= SEND CHAT =================
                case "send_chat": {

                    int friendId = getPositiveId(
                            map.get("toId")
                    );

                    String messageText = getString(
                            map.get("message")
                    );

                    if (messageText == null
                            || messageText.trim().isEmpty()) {
                        return;
                    }

                    ChatService.saveNewChat(
                            userId,
                            friendId,
                            messageText,
                            "chat"
                    );

                    break;
                }

                // ================= GET CHAT LIST =================
                case "get_chat_list": {

                    ChatService.sendToUser(
                            userId,
                            ChatService.friendListEnvelope(
                                    ChatService.getFriendChatsForUser(
                                            userId
                                    )
                            )
                    );

                    break;
                }

                // ================= GET SINGLE CHAT =================
                case "get_single_chat": {

                    int friendId = getPositiveId(
                            map.get("friendId")
                    );

                    List<Chat> chats
                            = ChatService.getChatHistory(
                                    userId,
                                    friendId
                            );

                    Map<String, Object> envelope
                            = ChatService.singleChatEnvelope(chats);

                    envelope.put("friendId", friendId);

                    ChatService.sendToUser(
                            userId,
                            envelope
                    );

                    ChatService.sendToUser(
                            userId,
                            ChatService.friendListEnvelope(
                                    ChatService.getFriendChatsForUser(
                                            userId
                                    )
                            )
                    );

                    break;
                }

                // ================= SEND MESSAGE =================
                case "send_message": {

                    int friendId = getPositiveId(
                            map.get("toUserId")
                    );

                    String messageText = getString(
                            map.get("message")
                    );

                    if (messageText == null
                            || messageText.trim().isEmpty()) {
                        return;
                    }

                    ChatService.saveNewChat(
                            userId,
                            friendId,
                            messageText,
                            "new_message"
                    );

                    break;
                }

                // ================= GET FRIEND DATA =================
                case "get_friend_data": {

                    int friendId = getPositiveId(
                            map.get("friendId")
                    );

                    Map<String, Object> envelope
                            = UserService.getFriendData(friendId);

                    ChatService.sendToUser(
                            userId,
                            envelope
                    );

                    break;
                }

                // ================= GET ALL USERS =================
                case "get_all_users": {

                    Map<String, Object> envelope
                            = UserService.getAllUsers(userId);

                    ChatService.sendToUser(
                            userId,
                            envelope
                    );

                    break;
                }

                // ================= SAVE CONTACT =================
                case "save_new_contact": {

                    Object value = map.get("user");

                    if (!(value instanceof Map)) {
                        return;
                    }

                    Map<?, ?> userObject
                            = (Map<?, ?>) value;

                    String firstName = getString(
                            userObject.get("firstName")
                    );

                    String lastName = getString(
                            userObject.get("lastName")
                    );

                    String countryCode = getString(
                            userObject.get("countryCode")
                    );

                    String contactNo = getString(
                            userObject.get("contactNo")
                    );

                    if (firstName == null
                            || lastName == null
                            || countryCode == null
                            || contactNo == null) {

                        return;
                    }

                    User user = new User(
                            firstName,
                            lastName,
                            countryCode,
                            contactNo
                    );

                    Map<String, Object> envelope
                            = UserService.saveNewContact(
                                    userId,
                                    user
                            );

                    ChatService.sendToUser(
                            userId,
                            envelope
                    );

                    ChatService.sendToUser(
                            userId,
                            UserService.getAllUsers(userId)
                    );

                    break;
                }

                // ================= GET MY PROFILE =================
                case "set_user_profile": {

                    Map<String, Object> envelope
                            = UserService.getMyProfileData(
                                    userId
                            );

                    ChatService.sendToUser(
                            userId,
                            envelope
                    );

                    break;
                }

                case "message_delivered": {
                    int messageId = getPositiveId(map.get("messageId"));
                    ChatService.updateMessageStatus(userId, messageId, Status.DELIVERED);
                    break;
                }

                case "message_read": {
                    int messageId = getPositiveId(map.get("messageId"));
                    ChatService.updateMessageStatus(userId, messageId, Status.READ);
                    break;
                }

                default: {

                    System.out.println(
                            "Unknown WebSocket message type"
                    );

                    break;
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "WebSocket request failed: "
                    + e.getClass().getSimpleName()
            );

            closeSession(
                    session,
                    CloseReason.CloseCodes.UNEXPECTED_CONDITION,
                    "Request failed"
            );
        }
    }

    // ================= ON CLOSE =================
    @OnClose
    public void onClose(Session session) {

        synchronized (REGISTRY_LOCK) {

            if (userId > 0
                    && ACTIVE.get(userId) == session) {

                ACTIVE.remove(userId);

                ChatService.unregister(
                        userId,
                        session
                );

                UserService.updateLogOutStatus(userId);
            }
        }

        authToken = null;

        System.out.println(
                "WebSocket disconnected: " + userId
        );
    }

    // ================= ON ERROR =================
    @OnError
    public void onError(
            Session session,
            Throwable throwable
    ) {

        System.err.println(
                "WebSocket connection error"
        );

        closeSession(
                session,
                CloseReason.CloseCodes.UNEXPECTED_CONDITION,
                "Connection error"
        );
    }

    // ================= UTILITY METHODS =================
    private String getString(Object value) {

        return value instanceof String
                ? (String) value
                : null;
    }

    private int getPositiveId(Object value) {

        if (!(value instanceof Number)) {

            throw new IllegalArgumentException(
                    "Invalid user ID"
            );
        }

        double number = ((Number) value).doubleValue();

        if (number <= 0
                || number > Integer.MAX_VALUE
                || number != Math.floor(number)) {

            throw new IllegalArgumentException(
                    "Invalid user ID"
            );
        }

        return (int) number;
    }

    private void closeSession(
            Session session,
            CloseReason.CloseCode code,
            String reason
    ) {

        try {

            if (session != null && session.isOpen()) {

                session.close(
                        new CloseReason(code, reason)
                );
            }

        } catch (IOException e) {

            System.err.println(
                    "Unable to close WebSocket"
            );
        }
    }
}

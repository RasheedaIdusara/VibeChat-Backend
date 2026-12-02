package socket;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import entity.Chat;
import dto.ChatDTO;
import org.hibernate.LockMode;
import entity.FriendList;
import entity.Status;
import entity.User;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.websocket.Session;
import org.hibernate.Criteria;
import org.hibernate.Transaction;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Restrictions;
import util.HibernateUtil;
import service.AuthTokenService;
import javax.websocket.CloseReason;

/**
 * * * * @author HP
 */
public class ChatService {

    private static final ConcurrentHashMap<Integer, Connection> SESSIONS = new ConcurrentHashMap<>();
    private static final Gson GSON = new GsonBuilder().setDateFormat("yyyy-MM-dd' 'HH:mm:ss").create();
    public static final String URL = "https://49dda6b726ca.ngrok-free.app";

    private static final AuthTokenService AUTH_SERVICE
            = new AuthTokenService();

    private static class Connection {

        final Session session;
        final String token;

        Connection(Session session, String token) {
            this.session = session;
            this.token = token;
        }
    }

// ================= REGISTER =================
    public static void register(
            int userId,
            Session session,
            String token
    ) {
        SESSIONS.put(
                userId,
                new Connection(session, token)
        );
    }

// ================= UNREGISTER =================
    public static void unregister(
            int userId,
            Session session
    ) {
        SESSIONS.computeIfPresent(
                userId,
                (id, connection)
                -> connection.session == session
                        ? null
                        : connection
        );
    }

// ================= SEND TO USER =================
    public static void sendToUser(
            int userId,
            Object payload
    ) {

        Connection connection = SESSIONS.get(userId);

        if (connection == null
                || !connection.session.isOpen()) {
            return;
        }

        Session ws = connection.session;

        try {

            // Validate the recipient's authentication token
            Integer verifiedId
                    = AUTH_SERVICE.validateToken(
                            connection.token
                    );

            if (verifiedId == null
                    || verifiedId.intValue() != userId) {

                ws.close(new CloseReason(
                        CloseReason.CloseCodes.VIOLATED_POLICY,
                        "Session expired"
                ));

                return;
            }

            String json = GSON.toJson(payload);

            synchronized (ws) {

                if (ws.isOpen()
                        && SESSIONS.get(userId) == connection) {

                    ws.getBasicRemote().sendText(json);
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "WebSocket message delivery failed"
            );
        }
    }

    public static List<ChatSummary> getFriendChatsForUser(
            int userId
    ) {

        org.hibernate.Session s = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            Criteria c1 = s.createCriteria(Chat.class);

            c1.add(Restrictions.or(
                    Restrictions.eq("from.id", userId),
                    Restrictions.eq("to.id", userId)
            ));

            c1.addOrder(Order.desc("createdAt"));

            List<Chat> chats = c1.list();

            Map<Integer, Chat> latestChats
                    = new LinkedHashMap<>();

            Map<Integer, Integer> unreadCounts
                    = new HashMap<>();

            for (Chat chat : chats) {

                User friend
                        = chat.getFrom().getId() == userId
                        ? chat.getTo()
                        : chat.getFrom();

                int friendId = friend.getId();

                // Keep the latest message for each friend
                if (!latestChats.containsKey(friendId)) {
                    latestChats.put(friendId, chat);
                }

                // Count incoming unread messages
                if (chat.getTo().getId() == userId
                        && (chat.getStatus() == Status.SENT
                        || chat.getStatus() == Status.DELIVERED)) {

                    unreadCounts.put(
                            friendId,
                            unreadCounts.getOrDefault(
                                    friendId, 0
                            ) + 1
                    );
                }
            }

            List<ChatSummary> result = new ArrayList<>();

            for (Map.Entry<Integer, Chat> entry
                    : latestChats.entrySet()) {

                int friendId = entry.getKey();

                Chat chat = entry.getValue();

                User friend
                        = chat.getFrom().getId() == userId
                        ? chat.getTo()
                        : chat.getFrom();

                String friendName
                        = friend.getFirstName()
                        + " "
                        + friend.getLastName();

                String profileImage
                        = ProfileService.getProfileUrl(friendId);

                int unread
                        = unreadCounts.getOrDefault(friendId, 0);

                result.add(new ChatSummary(
                        friendId,
                        friendName,
                        chat.getMessage(),
                        chat.getCreatedAt(),
                        unread,
                        profileImage
                ));
            }

            return result;

        } catch (Exception e) {

            throw new RuntimeException(
                    "Data fetch failed", e
            );

        } finally {

            if (s != null && s.isOpen()) {
                s.close();
            }
        }
    }

   

    public static Map<String, Object> friendListEnvelope(List<ChatSummary> list) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "friend_list");
        envelope.put("payload", list);
        return envelope;
    }

    public static List<Chat> getChatHistory(int userId, int friendId) {

        org.hibernate.Session s = null;
        Transaction tr = null;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            tr = s.beginTransaction();

            Criteria c1 = s.createCriteria(Chat.class);

            c1.add(Restrictions.or(
                    Restrictions.and(
                            Restrictions.eq("from.id", userId),
                            Restrictions.eq("to.id", friendId)
                    ),
                    Restrictions.and(
                            Restrictions.eq("from.id", friendId),
                            Restrictions.eq("to.id", userId)
                    )
            ));

            c1.addOrder(Order.desc("createdAt"));

            List<Chat> chats = c1.list();

            for (Chat chat : chats) {

                org.hibernate.Hibernate.initialize(
                        chat.getFrom()
                );

                org.hibernate.Hibernate.initialize(
                        chat.getTo()
                );
            }

            tr.commit();

            return chats;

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

    public static Map<String, Object> singleChatEnvelope(List<Chat> chats) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "single_chat");
        List<ChatDTO> chatDTOs = new ArrayList<>();
        for (Chat chat : chats) {
            chatDTOs.add(new ChatDTO(chat));
        }
        envelope.put("payload", chatDTOs);

        return envelope;
    }

    public static void saveNewChat(int userId,int friendId,String message) {
        saveNewChat(
                userId,
                friendId,
                message,
                "new_message"
        );
    }

    public static void saveNewChat(
            int userId,
            int friendId,
            String message,
            String eventType
    ) {

        if (userId <= 0 || friendId <= 0
                || userId == friendId
                || message == null
                || message.trim().isEmpty()
                || message.length() > 10000) {

            throw new IllegalArgumentException(
                    "Invalid chat message"
            );
        }

        org.hibernate.Session s = null;
        Transaction tr = null;

        ChatDTO chatDTO;

        try {

            s = HibernateUtil
                    .getSessionFactory()
                    .openSession();

            tr = s.beginTransaction();

            // Lock both users in a consistent order
            User first = (User) s.get(
                    User.class,
                    Math.min(userId, friendId),
                    org.hibernate.LockMode.PESSIMISTIC_WRITE
            );

            User second = (User) s.get(
                    User.class,
                    Math.max(userId, friendId),
                    org.hibernate.LockMode.PESSIMISTIC_WRITE
            );

            if (first == null || second == null) {

                throw new IllegalArgumentException(
                        "User not found"
                );
            }

            User me
                    = first.getId() == userId
                    ? first : second;

            User friend
                    = first.getId() == friendId
                    ? first : second;

            // Create friend relationships if necessary
            ensureFriend(s, me, friend);
            ensureFriend(s, friend, me);

            // Create new message
            Date now = new Date();

            Chat chat = new Chat();

            chat.setFrom(me);
            chat.setTo(friend);
            chat.setMessage(message.trim());
            chat.setCreatedAt(now);
            chat.setUpdatedAt(now);
            chat.setFiles("FILE:");
            chat.setStatus(Status.SENT);

            s.save(chat);
            chatDTO = new ChatDTO(chat);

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

        // Notify both users after the transaction succeeds
        Map<String, Object> envelope = new HashMap<>();

        envelope.put("type", eventType);
        envelope.put("payload", chatDTO);

        sendToUser(userId, envelope);
        sendToUser(friendId, envelope);

        sendToUser(
                userId,
                friendListEnvelope(
                        getFriendChatsForUser(userId)
                )
        );

        sendToUser(
                friendId,
                friendListEnvelope(
                        getFriendChatsForUser(friendId)
                )
        );
    }

// ================= FRIEND RELATIONSHIP =================
    private static void ensureFriend(
            org.hibernate.Session s,
            User me,
            User friend
    ) {

        Criteria criteria = s.createCriteria(
                FriendList.class
        );

        criteria.add(Restrictions.eq("userId", me));
        criteria.add(Restrictions.eq("friendId", friend));

        criteria.setMaxResults(1);

        FriendList existing
                = (FriendList) criteria.uniqueResult();

        if (existing == null) {

            FriendList relationship = new FriendList();

            relationship.setUserId(me);
            relationship.setFriendId(friend);

            relationship.setDisplayName(
                    friend.getFirstName()
                    + " "
                    + friend.getLastName()
            );

            relationship.setStatus(Status.ACTIVE);

            s.save(relationship);
        }
    }

    // ================= MESSAGE ACKNOWLEDGEMENT =================
    public static void updateMessageStatus(int userId, int messageId,
            Status newStatus) {
        if (userId <= 0 || messageId <= 0
                || (newStatus != Status.DELIVERED && newStatus != Status.READ)) {
            return;
        }

        org.hibernate.Session s = null;
        Transaction tr = null;
        int senderId;
        int receiverId;
        Status effectiveStatus;
        try {
            s = HibernateUtil.getSessionFactory().openSession();
            tr = s.beginTransaction();
            Chat chat = (Chat) s.get(Chat.class, messageId,
                    LockMode.PESSIMISTIC_WRITE);
            // Only the authenticated recipient may acknowledge the message.
            if (chat == null || chat.getTo().getId() != userId) {
                tr.commit();
                return;
            }
            Status current = chat.getStatus();
            if (current != Status.SENT && current != Status.DELIVERED
                    && current != Status.READ) {
                tr.commit();
                return;
            }
            if (current == Status.SENT
                    || (current == Status.DELIVERED && newStatus == Status.READ)) {
                chat.setStatus(newStatus);
                chat.setUpdatedAt(new Date());
            }
            // Return current status even on repeated acknowledgements.
            effectiveStatus = chat.getStatus();
            senderId = chat.getFrom().getId();
            receiverId = chat.getTo().getId();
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

        Map<String, Object> payload = new HashMap<>();
        payload.put("id", messageId);
        payload.put("status", effectiveStatus);
        payload.put("fromId", senderId);
        payload.put("toId", receiverId);
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "message_status");
        envelope.put("payload", payload);
        sendToUser(senderId, envelope);
        sendToUser(receiverId, envelope);
        if (effectiveStatus == Status.READ) {
            sendToUser(receiverId,
                    friendListEnvelope(getFriendChatsForUser(receiverId)));
        }
    }
}
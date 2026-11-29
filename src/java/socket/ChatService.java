package socket;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import entity.Chat;
import entity.FriendList;
import entity.Status;
import entity.User;
import java.io.IOException;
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
import org.hibernate.criterion.Criterion;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Restrictions;
import util.HibernateUtil;

/**
 * * * * @author HP
 */
public class ChatService {

    private static final ConcurrentHashMap<Integer, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Gson GSON = new GsonBuilder().setDateFormat("yyyy-MM-dd' 'HH:mm:ss").create();
    public static final String URL = "https://49dda6b726ca.ngrok-free.app";

    public static void register(int userId, Session session) {
        ChatService.SESSIONS.put(userId, session);
    }

    public static void unregister(int userId) {
        SESSIONS.remove(userId);
    }

    public static void sendToUser(int userId, Object payload) {
        Session ws = SESSIONS.get(userId);
        if (ws != null && ws.isOpen()) {
            try {
                System.out.println(GSON.toJson(payload));
                ws.getBasicRemote().sendText(GSON.toJson(payload));
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    public static List<ChatSummary> getFriendChatsForUser(int userId) {
        try {
            org.hibernate.Session session = HibernateUtil.getSessionFactory().openSession();
            Criteria c1 = session.createCriteria(Chat.class);
            Criterion rest1 = Restrictions.or(Restrictions.eq("from.id", userId), Restrictions.eq("to.id", userId));
            c1.add(rest1);
            c1.addOrder(Order.desc("updatedAt"));
            List<Chat> chats = c1.list();
            Map<Integer, ChatSummary> map = new LinkedHashMap<>();

            if (!chats.isEmpty()) {
                int unread = 0;

                for (Chat chat : chats) {
                    User friend = chat.getFrom().getId() == userId ? chat.getTo() : chat.getFrom();
                    if (!map.containsKey(friend.getId())) {
                        String profileImage = ChatService.URL + "/VibeChat/profile-images/" + friend.getId() + "/profile1.png";
                        unread += 0;
                        map.put(friend.getId(), new ChatSummary(friend.getId(), friend != null ? friend.getFirstName() + " " + friend.getLastName() : friend.getContactNo(), chat.getMessage(), chat.getUpdatedAt(), unread, profileImage));
                    }
                }

            }

            return new ArrayList<>(map.values());
        } catch (Exception e) {
            throw new RuntimeException("Data fetch failed");
        }
    }

    public static void deliverChat(Chat chat) {
        org.hibernate.Session session = HibernateUtil.getSessionFactory().openSession();
        Transaction tr = session.beginTransaction();
        session.persist(chat);
        tr.commit();
        session.close();
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "chat");
        envelope.put("payload", chat);
        sendToUser(chat.getTo().getId(), envelope);
        sendToUser(chat.getFrom().getId(), envelope);
        sendToUser(chat.getTo().getId(), friendListEnvelope(getFriendChatsForUser(chat.getTo().getId())));
        sendToUser(chat.getFrom().getId(), friendListEnvelope(getFriendChatsForUser(chat.getFrom().getId())));
    }

    public static Map<String, Object> friendListEnvelope(List<ChatSummary> list) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "friend_list");
        envelope.put("payload", list);
        return envelope;
    }

    public static List<Chat> getChatHistory(int userId, int friendId) {
        org.hibernate.Session session = HibernateUtil.getSessionFactory().openSession();
        try {
            Criteria c = session.createCriteria(Chat.class);
            c.add(Restrictions.or(
                    Restrictions.and(
                            Restrictions.eq("from.id", userId),
                            Restrictions.eq("to.id", friendId)
                    ),
                    Restrictions.and(
                            Restrictions.eq("from.id", friendId),
                            Restrictions.eq("to.id", userId)
                    )
            ));
            c.addOrder(Order.desc("createdAt"));
            List<Chat> list = c.list();

            Transaction tr = session.beginTransaction();

            for (Chat chat : list) {

                if (chat.getFrom().getId() == friendId
                        && chat.getTo().getId() == userId
                        && chat.getStatus().equals(Status.DELIVERED)) {
                    chat.setStatus(Status.READ);
                    session.update(chat);
                }
            }
            tr.commit();
            return list;
        } finally {
            session.close();
        }

    }

    public static Map<String, Object> singleChatEnvelope(List<Chat> chats) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "single_chat");
        envelope.put("payload", chats);

        return envelope;
    }
    
    public static void saveNewChat(int userId, int friendId, String message) {

        org.hibernate.Session s = HibernateUtil.getSessionFactory().openSession();
        Transaction tr = s.beginTransaction();
        User me = (User) s.get(User.class, userId);
        User friend = (User) s.get(User.class, friendId);

        Criteria c1 = s.createCriteria(FriendList.class);
        // see if I have a friend
        c1.add(Restrictions.and(Restrictions.eq("userId", me), Restrictions.eq("friendId", friend)));
        FriendList fl1 = (FriendList) c1.uniqueResult();
        if (fl1 == null) {
            FriendList friend1 = new FriendList();
            friend1.setFriendId(friend);
            friend1.setUserId(me);
            friend1.setStatus(Status.ACTIVE);
            s.save(friend1);
        }

        Criteria c2 = s.createCriteria(FriendList.class);
        c2.add(Restrictions.and(Restrictions.eq("userId", friend), Restrictions.eq("friendId", me)));
        FriendList fl2 = (FriendList) c2.uniqueResult();
        if (fl2 == null) {
            FriendList friend1 = new FriendList();
            friend1.setFriendId(me);
            friend1.setUserId(friend);
            friend1.setStatus(Status.ACTIVE);
            s.save(friend1);
        }

        Chat chat = new Chat();
        chat.setFrom(me);
        chat.setTo(friend);
        chat.setMessage(message);
        chat.setCreatedAt(new Date());
        chat.setUpdatedAt(new Date());
        chat.setFiles("FILE:");
        s.save(chat);
        tr.commit();
        s.close();

        Map<String, Object> envelope = new HashMap();
        envelope.put("type", "new_message");
        envelope.put("payload", chat);

        // Update both side -> SingleChatScreen
        ChatService.sendToUser(chat.getFrom().getId(), envelope); // from single chat
        ChatService.sendToUser(chat.getTo().getId(), envelope); // to single chat

        //Update both side -> HomeChatList
        List<ChatSummary> fromList = ChatService.getFriendChatsForUser(chat.getFrom().getId());//from List
        List<ChatSummary> toList = ChatService.getFriendChatsForUser(chat.getTo().getId()); // toList
        Map<String, Object> fromMap = ChatService.friendListEnvelope(fromList); // from
        Map<String, Object> toMap = ChatService.friendListEnvelope(toList); //to

        ChatService.sendToUser(chat.getFrom().getId(), fromMap); // update from home chat
        ChatService.sendToUser(chat.getTo().getId(), toMap); // update to home chat
    }
}

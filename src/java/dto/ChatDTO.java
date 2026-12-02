package dto;

import entity.Chat;
import entity.Status;
import entity.User;
import java.io.Serializable;
import java.util.Date;

public class ChatDTO implements Serializable {

    private int id;
    private UserInfo from;
    private UserInfo to;
    private String message;
    private String files;
    private Status status;
    private Date createdAt;
    private Date updatedAt;

    public ChatDTO(Chat chat) {

        this.id = chat.getId();

        this.from = new UserInfo(chat.getFrom());
        this.to = new UserInfo(chat.getTo());

        this.message = chat.getMessage();
        this.files = chat.getFiles();
        this.status = chat.getStatus();

        this.createdAt = chat.getCreatedAt();
        this.updatedAt = chat.getUpdatedAt();
    }

    // ================= LIMITED USER INFORMATION =================

    public static class UserInfo implements Serializable {

        private int id;
        private String firstName;
        private String lastName;

        public UserInfo(User user) {

            this.id = user.getId();
            this.firstName = user.getFirstName();
            this.lastName = user.getLastName();
        }
    }
}
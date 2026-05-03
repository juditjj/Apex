package com.example.apex;

import com.google.firebase.firestore.Exclude;
import com.google.firebase.firestore.PropertyName;

public class BulletinMessage {

    @PropertyName("username")
    private String username;

    @PropertyName("messageContent")
    private String messageContent;

    @PropertyName("timestamp")
    private long timestamp;

    @PropertyName("type")
    private String type = "TEXT";

    private String documentId;

    public BulletinMessage() {}

    // Main Constructor - Removed isSos argument
    public BulletinMessage(String username, String messageContent, long timestamp) {
        this.username = username;
        this.messageContent = messageContent;
        this.timestamp = timestamp;
        this.type = "TEXT";
    }

    // Simplified Constructor - Now identical, keeping for compatibility
    public BulletinMessage(String username, String messageContent, long timestamp, boolean isSosIgnored) {
        this(username, messageContent, timestamp);
    }

    @Exclude
    public String getUniqueId() {
        return (username != null ? username : "unknown") + "_" + timestamp;
    }

    @PropertyName("username")
    public String getUsername() { return username; }

    @PropertyName("username")
    public void setUsername(String username) { this.username = username; }

    @PropertyName("messageContent")
    public String getMessageContent() { return messageContent; }

    @PropertyName("messageContent")
    public void setMessageContent(String messageContent) { this.messageContent = messageContent; }

    @PropertyName("timestamp")
    public long getTimestamp() { return timestamp; }

    @PropertyName("timestamp")
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }

    @PropertyName("type")
    public String getType() { return type; }

    @PropertyName("type")
    public void setType(String type) { this.type = type; }

    @Exclude
    public String getDocumentId() { return documentId; }
    public void setDocumentId(String documentId) { this.documentId = documentId; }

    @Exclude
    public String getSender() { return username; }

    @Exclude
    public String getContent() { return messageContent; }
}
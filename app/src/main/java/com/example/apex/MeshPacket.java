package com.example.apex;

import java.io.Serializable;

public class MeshPacket implements Serializable {
    private String senderId;
    private String senderName;
    private String type; // "PUBLIC" or "PRIVATE"
    private String channelKey; // For private chats
    private String content; // Text or JSON for complex data
    private long timestamp;
    private String messageId;
    private int ttl; // Time to live (hops)

    public MeshPacket() {}

    public MeshPacket(String senderId, String senderName, String type, String channelKey, String content, long timestamp, String messageId, int ttl) {
        this.senderId = senderId;
        this.senderName = senderName;
        this.type = type;
        this.channelKey = channelKey;
        this.content = content;
        this.timestamp = timestamp;
        this.messageId = messageId;
        this.ttl = ttl;
    }

    public String getSenderId() { return senderId; }
    public String getSenderName() { return senderName; }
    public String getType() { return type; }
    public String getChannelKey() { return channelKey; }
    public String getContent() { return content; }
    public long getTimestamp() { return timestamp; }
    public String getMessageId() { return messageId; }
    public int getTtl() { return ttl; }

    public void setTtl(int ttl) { this.ttl = ttl; }
}
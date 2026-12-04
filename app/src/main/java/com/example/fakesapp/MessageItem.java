package com.example.fakesapp;

public class MessageItem {

    public static final String STATUS_SENT = "sent";
    public static final String STATUS_DELIVERED = "delivered";
    public static final String STATUS_READ = "read";
    public static final String TYPE_DELETED = "deleted";
    public static final String TYPE_TEXT = "text";
    public static final String TYPE_IMAGE = "image";

    private String id;
    private String conversationId;
    private String senderId;
    private String senderName;
    private String content;
    private String messageType;
    private String createdAt;
    private String deliveredAt;
    private String readAt;
    private String deletedAt;
    private String status;

    public MessageItem() {
    }

    public boolean isImage() {
        return TYPE_IMAGE.equalsIgnoreCase(messageType);
    }
    public MessageItem(
            String id,
            String conversationId,
            String senderId,
            String content,
            String createdAt,
            String status
    ) {
        this.id = id;
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.content = content;
        this.createdAt = createdAt;
        setStatus(status);
    }

    public MessageItem(
            String id,
            String conversationId,
            String senderId,
            String content,
            String messageType,
            String createdAt,
            String deliveredAt,
            String readAt
    ) {
        this.id = id;
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.content = content;
        this.messageType = messageType;
        this.createdAt = createdAt;
        this.deliveredAt = deliveredAt;
        this.readAt = readAt;
    }

    public MessageItem(
            String id,
            String conversationId,
            String senderId,
            String content,
            String messageType,
            String createdAt,
            String status,
            String deliveredAt,
            String readAt,
            String deletedAt
    ) {
        this.id = id;
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.content = content;
        this.messageType = messageType;
        this.createdAt = createdAt;
        this.status = status;
        this.deliveredAt = deliveredAt;
        this.readAt = readAt;
        this.deletedAt = deletedAt;
    }

    public boolean isSentByMe(String currentUserId) {
        return currentUserId != null && currentUserId.equals(senderId);
    }

    public boolean isDeleted() {
        return TYPE_DELETED.equalsIgnoreCase(messageType)
                || (deletedAt != null && !deletedAt.trim().isEmpty());
    }

    public void markAsDeleted() {
        this.content = "";
        this.messageType = TYPE_DELETED;
        this.deletedAt = "deleted";
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getConversationId() { return conversationId; }
    public void setConversationId(String conversationId) { this.conversationId = conversationId; }

    public String getSenderId() { return senderId; }
    public void setSenderId(String senderId) { this.senderId = senderId; }

    public String getSenderName() { return senderName; }
    public void setSenderName(String senderName) { this.senderName = senderName; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getMessageType() { return messageType; }
    public void setMessageType(String messageType) { this.messageType = messageType; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(String deliveredAt) { this.deliveredAt = deliveredAt; }

    public String getReadAt() { return readAt; }
    public void setReadAt(String readAt) { this.readAt = readAt; }

    public String getDeletedAt() { return deletedAt; }
    public void setDeletedAt(String deletedAt) { this.deletedAt = deletedAt; }

    public String getStatus() { return status; }

    public void setStatus(String status) {
        this.status = status;
        if (STATUS_DELIVERED.equalsIgnoreCase(status)) {
            if (this.deliveredAt == null || this.deliveredAt.isEmpty()) {
                this.deliveredAt = "delivered";
            }
        } else if (STATUS_READ.equalsIgnoreCase(status)) {
            if (this.deliveredAt == null || this.deliveredAt.isEmpty()) {
                this.deliveredAt = "delivered";
            }
            if (this.readAt == null || this.readAt.isEmpty()) {
                this.readAt = "read";
            }
        }
    }
}
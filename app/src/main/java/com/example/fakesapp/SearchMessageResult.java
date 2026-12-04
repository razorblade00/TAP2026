package com.example.fakesapp;

public class SearchMessageResult {

    private final String messageId;
    private final String conversationId;
    private final String conversationType;
    private final String chatTitle;
    private final String senderId;
    private final String senderName;
    private final String content;
    private final String createdAt;

    public SearchMessageResult(
            String messageId,
            String conversationId,
            String conversationType,
            String chatTitle,
            String senderId,
            String senderName,
            String content,
            String createdAt
    ) {
        this.messageId = messageId;
        this.conversationId = conversationId;
        this.conversationType = conversationType;
        this.chatTitle = chatTitle;
        this.senderId = senderId;
        this.senderName = senderName;
        this.content = content;
        this.createdAt = createdAt;
    }

    public String getMessageId() { return messageId; }
    public String getConversationId() { return conversationId; }
    public String getConversationType() { return conversationType; }
    public String getChatTitle() { return chatTitle; }
    public String getSenderId() { return senderId; }
    public String getSenderName() { return senderName; }
    public String getContent() { return content; }
    public String getCreatedAt() { return createdAt; }
}
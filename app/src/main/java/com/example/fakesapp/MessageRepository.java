package com.example.fakesapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class MessageRepository {

    private static final String SUPABASE_URL = BuildConfig.SUPABASE_URL;
    private static final String SUPABASE_ANON_KEY = BuildConfig.SUPABASE_PUBLISHABLE_KEY;
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    public interface FetchMessagesCallback {
        void onSuccess(List<MessageItem> messages);
        void onError(String errorMessage);
    }

    public interface SendMessageCallback {
        void onSuccess(MessageItem sentMessage);
        void onError(String errorMessage);
    }

    public interface LastSeenCallback {
        void onSuccess(String lastSeenIso);
        void onError(String errorMessage);
    }

    public interface DeleteMessageCallback {
        void onSuccess();
        void onError(String errorMessage);
    }

    public interface SearchMessagesCallback {
        void onSuccess(List<SearchMessageResult> results);
        void onError(String errorMessage);
    }

    public interface GroupMembersCallback {
        void onSuccess(
                boolean isGroup,
                List<String> memberNames,
                Map<String, String> memberNamesMap,
                Map<String, String> memberAvatarsMap,
                ArrayList<Usuario> membersList
        );
        void onError(String errorMessage);
    }

    public interface RealtimeChatCallback {
        void onNewMessage(MessageItem message);
        void onMessageStatusUpdated(String messageId, String newStatus);
        void onPeerTypingChanged(boolean isTyping);
        void onPeerPresenceChanged(boolean isOnline);
        void onError(String errorMessage);
        void onMessageDeleted(String messageId);
    }

    private final OkHttpClient httpClient;
    private final ExecutorService executorService;
    private final Handler mainHandler;
    private final Map<String, String> memberNamesCache = new ConcurrentHashMap<>();

    private WebSocket activeWebSocket;
    private ScheduledExecutorService heartbeatScheduler;
    private ScheduledFuture<?> heartbeatTask;
    private final AtomicInteger refCounter = new AtomicInteger(1);

    private String currentTopic = "";
    private String currentUserId = "";
    private String currentAccessToken = "";
    private boolean manualDisconnect = false;
    private boolean peerCurrentlyOnline = false;

    public MessageRepository() {
        this.httpClient = new OkHttpClient.Builder()
                .pingInterval(25, TimeUnit.SECONDS)
                .build();
        this.executorService = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    // =========================================================================
    // 1. OBTENER MIEMBROS DE LA CONVERSACIÓN (NOMBRES + AVATARES)
    // =========================================================================

    public void fetchConversationMembers(
            String accessToken,
            String conversationId,
            String currentUserId,
            GroupMembersCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || conversationId == null || conversationId.trim().isEmpty()) {
            if (callback != null) {
                mainHandler.post(() -> callback.onError("Parámetros inválidos."));
            }
            return;
        }

        executorService.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("p_conversation_id", conversationId.trim());

                RequestBody body = RequestBody.create(payload.toString(), JSON);
                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/rpc/get_conversation_members_info")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .post(body)
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        if (callback != null) {
                            mainHandler.post(() -> callback.onError(e.getMessage()));
                        }
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        String respBody = response.body() != null ? response.body().string() : "[]";
                        if (!response.isSuccessful()) {
                            if (callback != null) {
                                mainHandler.post(() -> callback.onError("Error (" + response.code() + "): " + respBody));
                            }
                            return;
                        }

                        try {
                            JSONArray arr = new JSONArray(respBody);
                            List<String> nombres = new ArrayList<>();
                            Map<String, String> namesMap = new HashMap<>();
                            Map<String, String> avatarsMap = new HashMap<>();
                            ArrayList<Usuario> membersList = new ArrayList<>();

                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject p = arr.getJSONObject(i);
                                String uid = p.optString("user_id", "");
                                String displayName = p.optString("display_name", "Usuario");
                                String email = p.optString("email", "");
                                String avatarUrl = p.optString("avatar_url", "");

                                if (!uid.isEmpty()) {
                                    memberNamesCache.put(uid, displayName);
                                    namesMap.put(uid, displayName);
                                    avatarsMap.put(uid, avatarUrl);
                                }

                                boolean isMe = currentUserId != null && currentUserId.equals(uid);
                                String labelNombre = isMe ? displayName + " (Tú)" : displayName;
                                Usuario u = new Usuario(uid, labelNombre, email, avatarUrl, "");

                                if (isMe) {
                                    nombres.add(0, "Tú");
                                    membersList.add(0, u);
                                } else {
                                    nombres.add(displayName);
                                    membersList.add(u);
                                }
                            }

                            boolean isGroup = arr.length() > 2;
                            if (callback != null) {
                                mainHandler.post(() -> callback.onSuccess(
                                        isGroup,
                                        nombres,
                                        namesMap,
                                        avatarsMap,
                                        membersList
                                ));
                            }
                        } catch (Exception e) {
                            if (callback != null) {
                                mainHandler.post(() -> callback.onError(e.getMessage()));
                            }
                        }
                    }
                });
            } catch (Exception e) {
                if (callback != null) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }
            }
        });
    }
    // =========================================================================
    // 2. CARGAR HISTORIAL DE MENSAJES (REST)
    // =========================================================================

    public void fetchMessages(
            String accessToken,
            String conversationId,
            FetchMessagesCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            postErrorFetch(callback, "Sesión no válida.");
            return;
        }
        if (conversationId == null || conversationId.trim().isEmpty()) {
            postErrorFetch(callback, "Conversación no válida.");
            return;
        }

        executorService.execute(() -> {
            HttpUrl parsedUrl = HttpUrl.parse(SUPABASE_URL + "/rest/v1/messages");
            if (parsedUrl == null) {
                postErrorFetch(callback, "URL de Supabase inválida.");
                return;
            }

            HttpUrl url = parsedUrl.newBuilder()
                    .addQueryParameter("select", "id,conversation_id,sender_id,content,message_type,created_at,status,delivered_at,read_at,deleted_at")
                    .addQueryParameter("conversation_id", "eq." + conversationId.trim())
                    .addQueryParameter("order", "created_at.desc")
                    .addQueryParameter("limit", "60")
                    .build();

            Request request = new Request.Builder()
                    .url(url)
                    .addHeader("apikey", SUPABASE_ANON_KEY)
                    .addHeader("Authorization", "Bearer " + accessToken)
                    .get()
                    .build();

            httpClient.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    postErrorFetch(callback, "Error de red al cargar mensajes: " + e.getMessage());
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    String body = response.body() != null ? response.body().string() : "";
                    if (!response.isSuccessful()) {
                        postErrorFetch(callback, "Error (" + response.code() + "): " + body);
                        return;
                    }

                    try {
                        JSONArray array = new JSONArray(body);
                        List<MessageItem> items = new ArrayList<>();
                        for (int i = array.length() - 1; i >= 0; i--) {
                            JSONObject obj = array.optJSONObject(i);
                            if (obj != null) {
                                items.add(parseMessage(obj));
                            }
                        }
                        mainHandler.post(() -> callback.onSuccess(items));
                    } catch (Exception e) {
                        postErrorFetch(callback, "Error al leer mensajes: " + e.getMessage());
                    }
                }
            });
        });
    }

    // =========================================================================
    // 3. ENVIAR MENSAJE DE TEXTO (REST)
    // =========================================================================

    public void sendMessage(
            String accessToken,
            String conversationId,
            String senderId,
            String content,
            SendMessageCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            postErrorSend(callback, "Sesión no válida.");
            return;
        }
        if (conversationId == null || conversationId.trim().isEmpty()) {
            postErrorSend(callback, "Conversación no válida.");
            return;
        }
        if (senderId == null || senderId.trim().isEmpty()) {
            postErrorSend(callback, "No se pudo identificar al remitente.");
            return;
        }
        if (content == null || content.trim().isEmpty()) {
            postErrorSend(callback, "El mensaje no puede estar vacío.");
            return;
        }

        executorService.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("conversation_id", conversationId.trim());
                payload.put("sender_id", senderId.trim());
                payload.put("content", content.trim());
                payload.put("message_type", MessageItem.TYPE_TEXT);
                payload.put("status", MessageItem.STATUS_SENT);

                RequestBody body = RequestBody.create(payload.toString(), JSON);
                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/messages")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "return=representation")
                        .post(body)
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        postErrorSend(callback, "Error de red al enviar: " + e.getMessage());
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        String respBody = response.body() != null ? response.body().string() : "";
                        if (!response.isSuccessful()) {
                            postErrorSend(callback, "Error al enviar (" + response.code() + "): " + respBody);
                            return;
                        }

                        try {
                            JSONArray array = new JSONArray(respBody);
                            if (array.length() > 0) {
                                MessageItem sent = parseMessage(array.getJSONObject(0));
                                mainHandler.post(() -> callback.onSuccess(sent));
                            } else {
                                postErrorSend(callback, "Respuesta vacía del servidor al enviar.");
                            }
                        } catch (Exception e) {
                            postErrorSend(callback, "Error al procesar mensaje enviado: " + e.getMessage());
                        }
                    }
                });
            } catch (Exception e) {
                postErrorSend(callback, "Error al preparar el envío: " + e.getMessage());
            }
        });
    }

    // =========================================================================
    // 4. ENVIAR IMAGEN (SUPABASE STORAGE + MESSAGES)
    // =========================================================================

    public void sendImageMessage(
            Context context,
            String accessToken,
            String conversationId,
            String senderId,
            Uri imageUri,
            SendMessageCallback callback
    ) {
        if (context == null || imageUri == null
                || accessToken == null || accessToken.trim().isEmpty()
                || conversationId == null || conversationId.trim().isEmpty()
                || senderId == null || senderId.trim().isEmpty()) {
            postErrorSend(callback, "Parámetros inválidos para enviar imagen.");
            return;
        }

        executorService.execute(() -> {
            try {
                byte[] jpegBytes = comprimirImagenAJpeg(context, imageUri, 1280, 82);
                if (jpegBytes == null || jpegBytes.length == 0) {
                    postErrorSend(callback, "No se pudo procesar la imagen seleccionada.");
                    return;
                }

                String fileName = conversationId.trim() + "/" + UUID.randomUUID().toString() + ".jpg";
                String uploadUrl = SUPABASE_URL + "/storage/v1/object/chat-media/" + fileName;

                RequestBody fileBody = RequestBody.create(jpegBytes, MediaType.parse("image/jpeg"));
                Request uploadRequest = new Request.Builder()
                        .url(uploadUrl)
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "image/jpeg")
                        .addHeader("x-upsert", "true")
                        .post(fileBody)
                        .build();

                try (Response uploadResponse = httpClient.newCall(uploadRequest).execute()) {
                    String uploadRespBody = uploadResponse.body() != null ? uploadResponse.body().string() : "";
                    if (!uploadResponse.isSuccessful()) {
                        postErrorSend(callback, "Error al subir imagen (" + uploadResponse.code() + "): " + uploadRespBody);
                        return;
                    }
                }

                String publicImageUrl = SUPABASE_URL + "/storage/v1/object/public/chat-media/" + fileName;

                JSONObject payload = new JSONObject();
                payload.put("conversation_id", conversationId.trim());
                payload.put("sender_id", senderId.trim());
                payload.put("content", publicImageUrl);
                payload.put("message_type", MessageItem.TYPE_IMAGE);
                payload.put("status", MessageItem.STATUS_SENT);

                RequestBody msgBody = RequestBody.create(payload.toString(), JSON);
                Request msgRequest = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/messages")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "return=representation")
                        .post(msgBody)
                        .build();

                httpClient.newCall(msgRequest).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        postErrorSend(callback, "Error de red al guardar imagen: " + e.getMessage());
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        String body = response.body() != null ? response.body().string() : "";
                        if (!response.isSuccessful()) {
                            postErrorSend(callback, "Error (" + response.code() + "): " + body);
                            return;
                        }

                        try {
                            JSONArray array = new JSONArray(body);
                            if (array.length() > 0) {
                                MessageItem sent = parseMessage(array.getJSONObject(0));
                                mainHandler.post(() -> callback.onSuccess(sent));
                            } else {
                                postErrorSend(callback, "Respuesta vacía al registrar la imagen.");
                            }
                        } catch (Exception e) {
                            postErrorSend(callback, "Error al procesar mensaje de imagen: " + e.getMessage());
                        }
                    }
                });
            } catch (Exception e) {
                postErrorSend(callback, "Error al enviar imagen: " + e.getMessage());
            }
        });
    }

    private byte[] comprimirImagenAJpeg(
            Context context,
            Uri uri,
            int maxDimension,
            int quality
    ) throws Exception {
        Bitmap original;
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            original = BitmapFactory.decodeStream(is);
        }
        if (original == null) return null;

        int width = original.getWidth();
        int height = original.getHeight();
        Bitmap scaled = original;

        if (width > maxDimension || height > maxDimension) {
            float ratio = Math.min((float) maxDimension / width, (float) maxDimension / height);
            int newW = Math.round(width * ratio);
            int newH = Math.round(height * ratio);
            scaled = Bitmap.createScaledBitmap(original, newW, newH, true);
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos);
        if (scaled != original) {
            scaled.recycle();
        }
        original.recycle();
        return baos.toByteArray();
    }

    // =========================================================================
    // 5. ELIMINACIÓN PARA TODOS Y BÚSQUEDA GLOBAL (RPCs)
    // =========================================================================

    public void deleteMessageForEveryone(
            String accessToken,
            String messageId,
            DeleteMessageCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || messageId == null || messageId.trim().isEmpty()) {
            if (callback != null) {
                mainHandler.post(() -> callback.onError("Parámetros inválidos para eliminar."));
            }
            return;
        }

        executorService.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("p_message_id", messageId.trim());

                RequestBody body = RequestBody.create(payload.toString(), JSON);
                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/rpc/delete_message_for_everyone")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .post(body)
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        if (callback != null) {
                            mainHandler.post(() -> callback.onError("Error de red: " + e.getMessage()));
                        }
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        String respBody = response.body() != null ? response.body().string() : "";
                        if (response.isSuccessful()) {
                            if (callback != null) {
                                mainHandler.post(callback::onSuccess);
                            }
                        } else {
                            if (callback != null) {
                                mainHandler.post(() -> callback.onError("No se pudo eliminar (" + response.code() + "): " + respBody));
                            }
                        }
                    }
                });
            } catch (Exception e) {
                if (callback != null) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }
            }
        });
    }

    public void searchMessages(
            String accessToken,
            String query,
            SearchMessagesCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            if (callback != null) {
                mainHandler.post(() -> callback.onError("Sesión no válida."));
            }
            return;
        }
        String cleanQuery = query != null ? query.trim() : "";
        if (cleanQuery.length() < 2) {
            if (callback != null) {
                mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
            }
            return;
        }

        executorService.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("p_query", cleanQuery);

                RequestBody body = RequestBody.create(payload.toString(), JSON);
                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/rpc/search_messages")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .post(body)
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        if (callback != null) {
                            mainHandler.post(() -> callback.onError("Error de red: " + e.getMessage()));
                        }
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        String respBody = response.body() != null ? response.body().string() : "[]";
                        if (!response.isSuccessful()) {
                            if (callback != null) {
                                mainHandler.post(() -> callback.onError("Error (" + response.code() + "): " + respBody));
                            }
                            return;
                        }

                        try {
                            JSONArray arr = new JSONArray(respBody);
                            List<SearchMessageResult> results = new ArrayList<>();
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject obj = arr.getJSONObject(i);
                                results.add(new SearchMessageResult(
                                        obj.optString("message_id", ""),
                                        obj.optString("conversation_id", ""),
                                        obj.optString("conversation_type", "direct"),
                                        obj.optString("chat_title", "Chat"),
                                        obj.optString("sender_id", ""),
                                        obj.optString("sender_name", "Usuario"),
                                        obj.optString("content", ""),
                                        obj.optString("created_at", "")
                                ));
                            }
                            if (callback != null) {
                                mainHandler.post(() -> callback.onSuccess(results));
                            }
                        } catch (Exception e) {
                            if (callback != null) {
                                mainHandler.post(() -> callback.onError("Error al leer resultados: " + e.getMessage()));
                            }
                        }
                    }
                });
            } catch (Exception e) {
                if (callback != null) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }
            }
        });
    }

    // =========================================================================
    // 6. MARCAR MENSAJES COMO ENTREGADOS / LEÍDOS
    // =========================================================================

    public void markMessagesAsRead(
            String accessToken,
            String conversationId,
            String currentUserId
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || conversationId == null || conversationId.trim().isEmpty()
                || currentUserId == null || currentUserId.trim().isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                String nowIso = obtenerTimestampUtcIso();

                JSONObject payloadDelivered = new JSONObject();
                payloadDelivered.put("status", MessageItem.STATUS_DELIVERED);
                payloadDelivered.put("delivered_at", nowIso);

                HttpUrl urlDelivered = HttpUrl.parse(SUPABASE_URL + "/rest/v1/messages")
                        .newBuilder()
                        .addQueryParameter("conversation_id", "eq." + conversationId.trim())
                        .addQueryParameter("sender_id", "neq." + currentUserId.trim())
                        .addQueryParameter("delivered_at", "is.null")
                        .build();

                Request reqDelivered = new Request.Builder()
                        .url(urlDelivered)
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .patch(RequestBody.create(payloadDelivered.toString(), JSON))
                        .build();

                try (Response resp = httpClient.newCall(reqDelivered).execute()) {
                }

                JSONObject payloadRead = new JSONObject();
                payloadRead.put("status", MessageItem.STATUS_READ);
                payloadRead.put("read_at", nowIso);

                HttpUrl urlRead = HttpUrl.parse(SUPABASE_URL + "/rest/v1/messages")
                        .newBuilder()
                        .addQueryParameter("conversation_id", "eq." + conversationId.trim())
                        .addQueryParameter("sender_id", "neq." + currentUserId.trim())
                        .addQueryParameter("read_at", "is.null")
                        .build();

                Request reqRead = new Request.Builder()
                        .url(urlRead)
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .patch(RequestBody.create(payloadRead.toString(), JSON))
                        .build();

                try (Response resp = httpClient.newCall(reqRead).execute()) {
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void markSingleMessageStatus(
            String accessToken,
            String messageId,
            String currentUserId,
            String newStatus
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || messageId == null || messageId.trim().isEmpty()
                || currentUserId == null || currentUserId.trim().isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                String nowIso = obtenerTimestampUtcIso();
                JSONObject payload = new JSONObject();
                payload.put("status", newStatus);

                if (MessageItem.STATUS_READ.equals(newStatus)) {
                    payload.put("delivered_at", nowIso);
                    payload.put("read_at", nowIso);
                } else if (MessageItem.STATUS_DELIVERED.equals(newStatus)) {
                    payload.put("delivered_at", nowIso);
                }

                HttpUrl url = HttpUrl.parse(SUPABASE_URL + "/rest/v1/messages")
                        .newBuilder()
                        .addQueryParameter("id", "eq." + messageId.trim())
                        .addQueryParameter("sender_id", "neq." + currentUserId.trim())
                        .build();

                Request request = new Request.Builder()
                        .url(url)
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .patch(RequestBody.create(payload.toString(), JSON))
                        .build();

                try (Response resp = httpClient.newCall(request).execute()) {
                }
            } catch (Exception ignored) {
            }
        });
    }

    // =========================================================================
    // 7. PRESENCIA Y ÚLTIMA CONEXIÓN (last_seen_at)
    // =========================================================================

    public void updateMyLastSeen(String accessToken) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/rpc/update_last_seen")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .post(RequestBody.create("{}", JSON))
                        .build();

                try (Response resp = httpClient.newCall(request).execute()) {
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void fetchOtherUserLastSeen(
            String accessToken,
            String conversationId,
            String currentUserId,
            LastSeenCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || conversationId == null || conversationId.trim().isEmpty()
                || currentUserId == null || currentUserId.trim().isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                HttpUrl membersUrl = HttpUrl.parse(SUPABASE_URL + "/rest/v1/conversation_members")
                        .newBuilder()
                        .addQueryParameter("select", "user_id")
                        .addQueryParameter("conversation_id", "eq." + conversationId.trim())
                        .addQueryParameter("user_id", "neq." + currentUserId.trim())
                        .addQueryParameter("limit", "1")
                        .build();

                Request membersReq = new Request.Builder()
                        .url(membersUrl)
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .get()
                        .build();

                String otherUserId = "";
                try (Response membersResp = httpClient.newCall(membersReq).execute()) {
                    if (membersResp.isSuccessful() && membersResp.body() != null) {
                        JSONArray arr = new JSONArray(membersResp.body().string());
                        if (arr.length() > 0) {
                            otherUserId = arr.getJSONObject(0).optString("user_id", "");
                        }
                    }
                }

                if (otherUserId.isEmpty()) {
                    if (callback != null) {
                        mainHandler.post(() -> callback.onSuccess(""));
                    }
                    return;
                }

                HttpUrl profileUrl = HttpUrl.parse(SUPABASE_URL + "/rest/v1/profiles")
                        .newBuilder()
                        .addQueryParameter("select", "last_seen_at")
                        .addQueryParameter("id", "eq." + otherUserId)
                        .addQueryParameter("limit", "1")
                        .build();

                Request profileReq = new Request.Builder()
                        .url(profileUrl)
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .get()
                        .build();

                try (Response profileResp = httpClient.newCall(profileReq).execute()) {
                    if (profileResp.isSuccessful() && profileResp.body() != null) {
                        JSONArray arr = new JSONArray(profileResp.body().string());
                        String lastSeen = "";
                        if (arr.length() > 0) {
                            JSONObject p = arr.getJSONObject(0);
                            if (!p.isNull("last_seen_at")) {
                                lastSeen = p.optString("last_seen_at", "");
                            }
                        }
                        String finalLastSeen = lastSeen;
                        if (callback != null) {
                            mainHandler.post(() -> callback.onSuccess(finalLastSeen));
                        }
                    }
                }
            } catch (Exception e) {
                if (callback != null) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }
            }
        });
    }

    // =========================================================================
    // 8. SUPABASE REALTIME (WEBSOCKET: INSERT + UPDATE + TYPING + PRESENCE)
    // =========================================================================

    private String activeConversationId = "";
    private volatile boolean channelJoined = false;

    public void connectRealtime(
            String accessToken,
            String conversationId,
            String currentUserId,
            RealtimeChatCallback callback
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || conversationId == null || conversationId.trim().isEmpty()
                || currentUserId == null || currentUserId.trim().isEmpty()) {
            return;
        }

        String cleanConvId = conversationId.trim();
        if (activeWebSocket != null && cleanConvId.equals(activeConversationId) && !manualDisconnect) {
            return;
        }

        disconnectRealtime();

        this.manualDisconnect = false;
        this.channelJoined = false;
        this.currentAccessToken = accessToken.trim();
        this.currentUserId = currentUserId.trim();
        this.activeConversationId = cleanConvId;
        this.currentTopic = "realtime:public:messages";

        String baseWs = SUPABASE_URL.trim()
                .replace("https://", "wss://")
                .replace("http://", "ws://");
        if (baseWs.endsWith("/")) {
            baseWs = baseWs.substring(0, baseWs.length() - 1);
        }

        String anonKey = SUPABASE_ANON_KEY.trim();
        String wsUrl = baseWs + "/realtime/v1/websocket?apikey=" + anonKey + "&vsn=1.0.0";

        Request request = new Request.Builder()
                .url(wsUrl)
                .build();

        this.activeWebSocket = httpClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                joinChatChannel(webSocket, activeConversationId);
                startHeartbeat(webSocket);
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                handleRealtimeFrame(webSocket, text, callback);
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                channelJoined = false;
                stopHeartbeat();
                if (!manualDisconnect && callback != null) {
                    String detalle = "";
                    try {
                        if (response != null && response.body() != null) {
                            detalle = " - " + response.body().string();
                        }
                    } catch (Exception ignored) {
                    }
                    final String msg = (t != null && t.getMessage() != null ? t.getMessage() : "Error WS") + detalle;
                    mainHandler.post(() -> callback.onError("WS: " + msg));
                }
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                channelJoined = false;
                stopHeartbeat();
            }
        });
    }

    private void joinChatChannel(WebSocket webSocket, String conversationId) {
        try {
            JSONArray postgresChanges = new JSONArray();

            JSONObject insertChange = new JSONObject();
            insertChange.put("event", "INSERT");
            insertChange.put("schema", "public");
            insertChange.put("table", "messages");
            insertChange.put("filter", "conversation_id=eq." + conversationId);
            postgresChanges.put(insertChange);

            JSONObject updateChange = new JSONObject();
            updateChange.put("event", "UPDATE");
            updateChange.put("schema", "public");
            updateChange.put("table", "messages");
            updateChange.put("filter", "conversation_id=eq." + conversationId);
            postgresChanges.put(updateChange);

            JSONObject broadcastConfig = new JSONObject();
            broadcastConfig.put("self", false);
            broadcastConfig.put("ack", false);

            JSONObject presenceConfig = new JSONObject();
            presenceConfig.put("key", currentUserId);

            JSONObject config = new JSONObject();
            config.put("broadcast", broadcastConfig);
            config.put("presence", presenceConfig);
            config.put("postgres_changes", postgresChanges);

            JSONObject payload = new JSONObject();
            payload.put("config", config);
            payload.put("access_token", currentAccessToken);

            JSONObject joinMsg = new JSONObject();
            joinMsg.put("topic", currentTopic);
            joinMsg.put("event", "phx_join");
            joinMsg.put("payload", payload);
            joinMsg.put("ref", String.valueOf(refCounter.getAndIncrement()));

            android.util.Log.d("SUPABASE_RT", "SEND JOIN: " + joinMsg);
            webSocket.send(joinMsg.toString());
        } catch (Exception ignored) {
        }
    }

    private void trackMyPresence(WebSocket webSocket) {
        // realtime:public:messages solo acepta postgres_changes (INSERT y UPDATE).
        // Enviar tramas "presence" a este tópico provoca "unmatched topic".
    }

    public void sendTypingStatus(boolean isTyping) {
        // realtime:public:messages no acepta tramas "broadcast".
        // Enviar tramas "broadcast" a este tópico provoca "unmatched topic".
    }

    private void startHeartbeat(WebSocket webSocket) {
        stopHeartbeat();
        heartbeatScheduler = Executors.newSingleThreadScheduledExecutor();
        heartbeatTask = heartbeatScheduler.scheduleAtFixedRate(() -> {
            try {
                JSONObject hb = new JSONObject();
                hb.put("topic", "phoenix");
                hb.put("event", "heartbeat");
                hb.put("payload", new JSONObject());
                hb.put("ref", String.valueOf(refCounter.getAndIncrement()));
                webSocket.send(hb.toString());
            } catch (Exception ignored) {
            }
        }, 25, 25, TimeUnit.SECONDS);
    }

    private void stopHeartbeat() {
        if (heartbeatTask != null) {
            heartbeatTask.cancel(true);
            heartbeatTask = null;
        }
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdownNow();
            heartbeatScheduler = null;
        }
    }

    private void handleRealtimeFrame(
            WebSocket webSocket,
            String text,
            RealtimeChatCallback callback
    ) {
        if (callback == null || text == null || text.isEmpty()) {
            return;
        }

        try {
            JSONObject frame = new JSONObject(text);
            String event = frame.optString("event", "");
            JSONObject payload = frame.optJSONObject("payload");

            if ("phx_reply".equals(event) && payload != null) {
                String status = payload.optString("status", "");
                String replyTopic = frame.optString("topic", "");

                if ("ok".equals(status) && replyTopic.equals(currentTopic)) {
                    channelJoined = true;
                    android.util.Log.d("SUPABASE_RT", "JOIN OK en: " + replyTopic);
                    trackMyPresence(webSocket);
                } else if ("error".equals(status)) {
                    android.util.Log.e("SUPABASE_RT", "PHX_REPLY ERROR: " + text);
                    JSONObject resp = payload.optJSONObject("response");
                    String reason = resp != null ? resp.optString("reason", resp.toString()) : payload.toString();
                    mainHandler.post(() -> callback.onError("RT reason: " + reason));
                }
                return;
            }

            if (payload == null) {
                return;
            }

            if ("presence_state".equals(event)) {
                boolean hasOtherOnline = false;
                Iterator<String> keys = payload.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (!key.equals(currentUserId)) {
                        JSONObject entry = payload.optJSONObject(key);
                        JSONArray metas = entry != null ? entry.optJSONArray("metas") : null;
                        if (metas != null && metas.length() > 0) {
                            hasOtherOnline = true;
                            break;
                        }
                    }
                }
                actualizarEstadoPresenciaPeer(hasOtherOnline, callback);
                return;
            }

            if ("presence_diff".equals(event)) {
                JSONObject joins = payload.optJSONObject("joins");
                if (joins != null) {
                    Iterator<String> joinKeys = joins.keys();
                    while (joinKeys.hasNext()) {
                        String key = joinKeys.next();
                        if (!key.equals(currentUserId)) {
                            actualizarEstadoPresenciaPeer(true, callback);
                            return;
                        }
                    }
                }

                JSONObject leaves = payload.optJSONObject("leaves");
                if (leaves != null) {
                    Iterator<String> leaveKeys = leaves.keys();
                    while (leaveKeys.hasNext()) {
                        String key = leaveKeys.next();
                        if (!key.equals(currentUserId)) {
                            actualizarEstadoPresenciaPeer(false, callback);
                            return;
                        }
                    }
                }
                return;
            }

            if ("postgres_changes".equals(event)) {
                JSONObject data = payload.optJSONObject("data");
                if (data == null) {
                    return;
                }

                String changeType = data.optString("type", "");
                JSONObject record = data.optJSONObject("record");
                if (record == null) {
                    return;
                }

                String recordConvId = record.optString("conversation_id", "");
                if (!activeConversationId.isEmpty() && !activeConversationId.equals(recordConvId)) {
                    return;
                }

                if ("INSERT".equalsIgnoreCase(changeType)) {
                    MessageItem newMessage = parseMessage(record);
                    mainHandler.post(() -> callback.onNewMessage(newMessage));
                } else if ("UPDATE".equalsIgnoreCase(changeType)) {
                    String msgId = record.optString("id", "");
                    String deletedAt = record.isNull("deleted_at") ? "" : record.optString("deleted_at", "");
                    String msgType = record.optString("message_type", "");

                    if (!msgId.isEmpty() && (!deletedAt.isEmpty() || MessageItem.TYPE_DELETED.equals(msgType))) {
                        mainHandler.post(() -> callback.onMessageDeleted(msgId));
                        return;
                    }

                    String newStatus = record.optString("status", MessageItem.STATUS_SENT);
                    if (!record.isNull("read_at") && !record.optString("read_at", "").isEmpty()) {
                        newStatus = MessageItem.STATUS_READ;
                    } else if (!record.isNull("delivered_at") && !record.optString("delivered_at", "").isEmpty()) {
                        newStatus = MessageItem.STATUS_DELIVERED;
                    }

                    final String finalStatus = newStatus;
                    if (!msgId.isEmpty()) {
                        mainHandler.post(() -> callback.onMessageStatusUpdated(msgId, finalStatus));
                    }
                }
            } else if ("broadcast".equals(event)) {
                String broadcastEvent = payload.optString("event", "");
                if ("typing".equals(broadcastEvent)) {
                    JSONObject inner = payload.optJSONObject("payload");
                    if (inner != null) {
                        String sender = inner.optString("user_id", "");
                        String convId = inner.optString("conversation_id", "");
                        if (!sender.isEmpty()
                                && !sender.equals(currentUserId)
                                && (convId.isEmpty() || convId.equals(activeConversationId))) {
                            boolean isTyping = inner.optBoolean("is_typing", false);
                            mainHandler.post(() -> callback.onPeerTypingChanged(isTyping));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void actualizarEstadoPresenciaPeer(
            boolean isOnline,
            RealtimeChatCallback callback
    ) {
        if (peerCurrentlyOnline != isOnline) {
            peerCurrentlyOnline = isOnline;
            mainHandler.post(() -> callback.onPeerPresenceChanged(isOnline));
        }
    }

    public void disconnectRealtime() {
        manualDisconnect = true;
        channelJoined = false;
        peerCurrentlyOnline = false;
        activeConversationId = "";
        stopHeartbeat();
        if (activeWebSocket != null) {
            try {
                activeWebSocket.close(1000, "Chat cerrado");
            } catch (Exception ignored) {
            }
            activeWebSocket = null;
        }
        currentTopic = "";
    }

    // =========================================================================
    // UTILIDADES
    // =========================================================================

    private MessageItem parseMessage(JSONObject obj) {
        String id = obj.optString("id", "");
        String convId = obj.optString("conversation_id", "");
        String senderId = obj.optString("sender_id", "");
        String content = obj.optString("content", "");
        String type = obj.optString("message_type", MessageItem.TYPE_TEXT);
        String createdAt = obj.optString("created_at", "");
        String status = obj.optString("status", MessageItem.STATUS_SENT);
        String deliveredAt = obj.isNull("delivered_at") ? "" : obj.optString("delivered_at", "");
        String readAt = obj.isNull("read_at") ? "" : obj.optString("read_at", "");
        String deletedAt = obj.isNull("deleted_at") ? "" : obj.optString("deleted_at", "");
        String senderName = memberNamesCache.getOrDefault(senderId, "");

        MessageItem item = new MessageItem(
                id,
                convId,
                senderId,
                content,
                type,
                createdAt,
                status,
                deliveredAt,
                readAt,
                deletedAt
        );
        item.setSenderName(senderName);
        return item;
    }

    private String obtenerTimestampUtcIso() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    private void postErrorFetch(FetchMessagesCallback callback, String msg) {
        if (callback != null) {
            mainHandler.post(() -> callback.onError(msg));
        }
    }

    private void postErrorSend(SendMessageCallback callback, String msg) {
        if (callback != null) {
            mainHandler.post(() -> callback.onError(msg));
        }
    }
}
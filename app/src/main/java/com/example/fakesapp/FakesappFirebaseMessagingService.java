package com.example.fakesapp;

import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class FakesappFirebaseMessagingService extends FirebaseMessagingService {

    private static final String TAG = "FakesappFCM";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private final OkHttpClient client = new OkHttpClient();

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        Log.d(TAG, "Nuevo token FCM generado: " + token);

        // Guardar siempre localmente primero
        DeviceTokenRepository.guardarTokenLocal(getApplicationContext(), token);

        JSONObject sesion = SessionManager.obtenerSesion(getApplicationContext());
        if (sesion == null) {
            return;
        }

        String accessToken = sesion.optString("access_token", "");
        String userId = extraerUserIdDeSesion(sesion, accessToken);

        if (!accessToken.isEmpty() && !userId.isEmpty()) {
            new DeviceTokenRepository().registrarTokenEnSupabase(accessToken, userId, token);
        }
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);

        Map<String, String> data = remoteMessage.getData();
        String messageId = data.get("message_id");
        String conversationId = data.get("conversation_id");
        String senderId = data.get("sender_id");
        String senderName = data.get("sender_name");
        String senderAvatar = data.get("sender_avatar");
        String content = data.get("content");

        // Respaldo si el servidor envió payload tipo "notification" en lugar de "data"
        if (remoteMessage.getNotification() != null) {
            if (senderName == null) senderName = remoteMessage.getNotification().getTitle();
            if (content == null) content = remoteMessage.getNotification().getBody();
        }

        if (senderName == null || senderName.isEmpty()) senderName = "Nuevo mensaje";
        if (content == null || content.isEmpty()) content = "Tienes un mensaje en Fakesapp";

        JSONObject sesion = SessionManager.obtenerSesion(getApplicationContext());
        String accessToken = sesion != null ? sesion.optString("access_token", "") : "";
        String myUserId = sesion != null ? extraerUserIdDeSesion(sesion, accessToken) : "";

        // Evitar notificarnos a nosotros mismos
        if (!myUserId.isEmpty() && myUserId.equals(senderId)) {
            return;
        }

        // 1. FASE 8: Confirmar a Supabase que el mensaje llegó al teléfono (Doble palomita gris)
        if (messageId != null && !messageId.isEmpty() && !accessToken.isEmpty()) {
            confirmarEntregaEnSupabase(accessToken, messageId);
        }

        if (conversationId != null && conversationId.equals(ChatActivity.activeConversationId)) {
            return;
        }

        // 2. FASE 9: Mostrar notificación delegando en NotificationHelper (usa ChatActivity.EXTRA_*)
        NotificationHelper.mostrarNotificacionMensaje(
                getApplicationContext(),
                senderName,
                content,
                conversationId,
                senderName,
                senderAvatar
        );
    }

    private void confirmarEntregaEnSupabase(String accessToken, String messageId) {
        try {
            JSONObject json = new JSONObject();
            json.put("p_message_id", messageId);

            RequestBody body = RequestBody.create(json.toString(), JSON_TYPE);
            Request request = new Request.Builder()
                    .url(BuildConfig.SUPABASE_URL + "/rest/v1/rpc/mark_message_delivered")
                    .post(body)
                    .addHeader("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                    .addHeader("Authorization", "Bearer " + accessToken)
                    .addHeader("Content-Type", "application/json")
                    .build();

            try (Response response = client.newCall(request).execute()) {
                Log.d(TAG, "ACK entrega enviado. Código HTTP: " + response.code());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error confirmando entrega de mensaje", e);
        }
    }

    /**
     * Obtiene el user_id desde el objeto JSON de sesión o decodificando el payload ("sub") del JWT.
     */
    private String extraerUserIdDeSesion(JSONObject sesion, String accessToken) {
        JSONObject userObj = sesion.optJSONObject("user");
        if (userObj != null) {
            String id = userObj.optString("id", "");
            if (!id.isEmpty()) {
                return id;
            }
        }

        String directId = sesion.optString("user_id", "");
        if (!directId.isEmpty()) {
            return directId;
        }

        if (accessToken != null && accessToken.contains(".")) {
            try {
                String[] parts = accessToken.split("\\.");
                if (parts.length >= 2) {
                    byte[] decoded = Base64.decode(
                            parts[1],
                            Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING
                    );
                    JSONObject payload = new JSONObject(new String(decoded, StandardCharsets.UTF_8));
                    return payload.optString("sub", "");
                }
            } catch (Exception e) {
                Log.w(TAG, "No se pudo extraer 'sub' del JWT", e);
            }
        }

        return "";
    }
}
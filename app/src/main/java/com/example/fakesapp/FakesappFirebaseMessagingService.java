package com.example.fakesapp;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

import java.util.Map;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class FakesappFirebaseMessagingService extends FirebaseMessagingService {

    private static final String TAG = "FakesappFCM";
    public static final String CHANNEL_ID = "fakesapp_mensajes_v1";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private final OkHttpClient client = new OkHttpClient();

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        Log.d(TAG, "Nuevo token FCM generado: " + token);

        SessionManager sessionManager = new SessionManager(getApplicationContext());
        String accessToken = sessionManager.getAccessToken();
        String userId = sessionManager.getUserId();

        if (accessToken != null && !accessToken.isEmpty() && userId != null) {
            registrarTokenEnSupabase(getApplicationContext(), accessToken, userId, token);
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
        String content = data.get("content");

        // Respaldo si el servidor envió payload tipo "notification" en lugar de "data"
        if (remoteMessage.getNotification() != null) {
            if (senderName == null) senderName = remoteMessage.getNotification().getTitle();
            if (content == null) content = remoteMessage.getNotification().getBody();
        }

        if (senderName == null || senderName.isEmpty()) senderName = "Nuevo mensaje";
        if (content == null || content.isEmpty()) content = "Tienes un mensaje en Fakesapp";

        SessionManager sessionManager = new SessionManager(getApplicationContext());
        String myUserId = sessionManager.getUserId();
        String accessToken = sessionManager.getAccessToken();

        // Evitar notificarnos a nosotros mismos
        if (myUserId != null && myUserId.equals(senderId)) {
            return;
        }

        // 1. FASE 8: Confirmar a Supabase que el mensaje llegó al teléfono (Doble palomita gris)
        if (messageId != null && !messageId.isEmpty() && accessToken != null) {
            confirmarEntregaEnSupabase(accessToken, messageId);
        }

        // 2. FASE 9: Mostrar la notificación en la barra del sistema
        mostrarNotificacionSistema(conversationId, senderId, senderName, content);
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

    private void mostrarNotificacionSistema(
            String conversationId,
            String senderId,
            String titulo,
            String cuerpo
    ) {
        crearCanalNotificaciones(this);

        Intent intent = new Intent(this, ChatActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (conversationId != null) intent.putExtra("conversation_id", conversationId);
        if (senderId != null) intent.putExtra("other_user_id", senderId);
        intent.putExtra("other_display_name", titulo);

        int requestCode = conversationId != null ? conversationId.hashCode() : (int) System.currentTimeMillis();
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher_round)
                .setContentTitle(titulo)
                .setContentText(cuerpo)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(cuerpo))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "Permiso POST_NOTIFICATIONS no concedido por el usuario.");
                return;
            }
        }

        int notificationId = conversationId != null ? conversationId.hashCode() : (int) System.currentTimeMillis();
        NotificationManagerCompat.from(this).notify(notificationId, builder.build());
    }

    public static void crearCanalNotificaciones(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Mensajes de Fakesapp",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Notificaciones de mensajes nuevos recibidos");
            channel.enableVibration(true);

            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    public static void registrarTokenEnSupabase(
            Context context,
            String accessToken,
            String userId,
            String fcmToken
    ) {
        new Thread(() -> {
            try {
                String deviceName = Build.MANUFACTURER + " " + Build.MODEL;
                JSONObject json = new JSONObject();
                json.put("user_id", userId);
                json.put("fcm_token", fcmToken);
                json.put("platform", "android");
                json.put("device_name", deviceName);
                json.put("is_active", true);

                RequestBody body = RequestBody.create(json.toString(), JSON_TYPE);
                Request request = new Request.Builder()
                        .url(BuildConfig.SUPABASE_URL + "/rest/v1/devices?on_conflict=fcm_token")
                        .post(body)
                        .addHeader("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "resolution=merge-duplicates")
                        .build();

                OkHttpClient http = new OkHttpClient();
                try (Response response = http.newCall(request).execute()) {
                    Log.d(TAG, "Upsert token FCM en devices HTTP: " + response.code());
                }
            } catch (Exception e) {
                Log.e(TAG, "Fallo al guardar token FCM en Supabase", e);
            }
        }).start();
    }
}
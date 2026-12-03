package com.example.fakesapp;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.TaskStackBuilder;

public class NotificationHelper {

    public static final String CHANNEL_ID_MENSAJES = "fakesapp_mensajes_chat";
    private static final String CHANNEL_NAME_MENSAJES = "Mensajes de chat";
    private static final String CHANNEL_DESC_MENSAJES = "Notificaciones de mensajes nuevos en Fakesapp";

    public static void crearCanalNotificaciones(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID_MENSAJES,
                    CHANNEL_NAME_MENSAJES,
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription(CHANNEL_DESC_MENSAJES);
            channel.enableVibration(true);

            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    public static void mostrarNotificacionMensaje(
            Context context,
            String titulo,
            String cuerpo,
            String conversationId,
            String senderName,
            String senderAvatar
    ) {
        crearCanalNotificaciones(context);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }

        boolean tieneConversacion = conversationId != null && !conversationId.trim().isEmpty();
        int notificationId = tieneConversacion
                ? conversationId.hashCode()
                : (int) (System.currentTimeMillis() & 0xfffffff);

        PendingIntent pendingIntent;

        if (tieneConversacion) {
            Intent homeIntent = new Intent(context, HomeActivity.class);
            homeIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

            Intent chatIntent = new Intent(context, ChatActivity.class);
            chatIntent.putExtra(ChatActivity.EXTRA_CONVERSATION_ID, conversationId);
            chatIntent.putExtra(ChatActivity.EXTRA_OTHER_USER_NAME, senderName != null ? senderName : titulo);
            chatIntent.putExtra(ChatActivity.EXTRA_OTHER_USER_AVATAR, senderAvatar != null ? senderAvatar : "");

            TaskStackBuilder stackBuilder = TaskStackBuilder.create(context);
            stackBuilder.addNextIntent(homeIntent);
            stackBuilder.addNextIntent(chatIntent);

            pendingIntent = stackBuilder.getPendingIntent(
                    notificationId,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
        } else {
            Intent homeIntent = new Intent(context, HomeActivity.class);
            homeIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

            pendingIntent = PendingIntent.getActivity(
                    context,
                    notificationId,
                    homeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID_MENSAJES)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(titulo != null && !titulo.isEmpty() ? titulo : "Nuevo mensaje")
                .setContentText(cuerpo != null ? cuerpo : "")
                .setStyle(new NotificationCompat.BigTextStyle().bigText(cuerpo))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        NotificationManagerCompat.from(context).notify(notificationId, builder.build());
    }
}
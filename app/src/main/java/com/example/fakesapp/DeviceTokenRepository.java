package com.example.fakesapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class DeviceTokenRepository {

    private static final String TAG = "DeviceTokenRepo";
    private static final String PREFS_FCM = "fakesapp_fcm_prefs";
    private static final String KEY_FCM_TOKEN = "fcm_token";

    private static final String SUPABASE_URL = BuildConfig.SUPABASE_URL;
    private static final String SUPABASE_ANON_KEY = BuildConfig.SUPABASE_PUBLISHABLE_KEY;
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient httpClient;
    private final ExecutorService executorService;

    public DeviceTokenRepository() {
        this.httpClient = new OkHttpClient();
        this.executorService = Executors.newSingleThreadExecutor();
    }

    public static void guardarTokenLocal(Context context, String token) {
        if (context == null || token == null || token.trim().isEmpty()) {
            return;
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_FCM, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_FCM_TOKEN, token.trim()).apply();
    }

    public static String obtenerTokenLocal(Context context) {
        if (context == null) {
            return "";
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_FCM, Context.MODE_PRIVATE);
        return prefs.getString(KEY_FCM_TOKEN, "");
    }

    public static void limpiarTokenLocal(Context context) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_FCM, Context.MODE_PRIVATE);
        prefs.edit().remove(KEY_FCM_TOKEN).apply();
    }

    public void registrarTokenEnSupabase(
            String accessToken,
            String userId,
            String fcmToken
    ) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || userId == null || userId.trim().isEmpty()
                || fcmToken == null || fcmToken.trim().isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                String nowIso = isoFormat.format(new Date());

                JSONObject payload = new JSONObject();
                payload.put("user_id", userId.trim());
                payload.put("fcm_token", fcmToken.trim());
                payload.put("platform", "android");
                payload.put("device_name", Build.MANUFACTURER + " " + Build.MODEL);
                payload.put("is_active", true);
                payload.put("updated_at", nowIso);

                RequestBody body = RequestBody.create(payload.toString(), JSON);

                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/devices?on_conflict=fcm_token")
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                        .post(body)
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        Log.e(TAG, "Error de red registrando token FCM", e);
                    }

                    @Override
                    public void onResponse(Call call, Response response) {
                        try {
                            if (!response.isSuccessful()) {
                                Log.w(TAG, "Supabase rechazó token FCM. HTTP: " + response.code());
                            }
                        } finally {
                            response.close();
                        }
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Excepción preparando registro de token FCM", e);
            }
        });
    }

    public void eliminarTokenEnSupabase(String accessToken, String fcmToken) {
        if (accessToken == null || accessToken.trim().isEmpty()
                || fcmToken == null || fcmToken.trim().isEmpty()) {
            return;
        }

        executorService.execute(() -> {
            try {
                Request request = new Request.Builder()
                        .url(SUPABASE_URL + "/rest/v1/devices?fcm_token=eq." + fcmToken.trim())
                        .addHeader("apikey", SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .delete()
                        .build();

                httpClient.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        Log.e(TAG, "Error eliminando token FCM al cerrar sesión", e);
                    }

                    @Override
                    public void onResponse(Call call, Response response) {
                        response.close();
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Excepción eliminando token FCM", e);
            }
        });
    }
}
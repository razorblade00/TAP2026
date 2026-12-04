package com.example.fakesapp;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;

public class HomeActivity extends AppCompatActivity {

    private View barraSuperiorHome;
    private ImageView ivPerfilPropio;
    private EditText etBuscarEnHome;
    private View contenedorTabsBusquedaHome;
    private TextView tabBuscarContactos;
    private TextView tabBuscarMensajes;
    private TextView tvEstadoHome;
    private RecyclerView rvConversaciones;
    private RecyclerView rvResultadosBusqueda;
    private RecyclerView rvResultadosMensajes;
    private FloatingActionButton fabDirectorio;

    private ConversationAdapter conversacionAdapter;
    private UsuarioAdapter busquedaContactoAdapter;
    private SearchMessageAdapter searchMessageAdapter;
    private ConversationRepository conversationRepository;
    private MessageRepository messageRepository;

    private final ExecutorService avatarExecutor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> requestNotificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    Toast.makeText(
                            this,
                            "Activa las notificaciones para recibir alertas de nuevos mensajes",
                            Toast.LENGTH_SHORT
                    ).show();
                }
            });

    private Runnable busquedaPendiente;
    private int numeroSolicitud = 0;
    private boolean buscandoMensajes = false;

    private String accessToken = "";
    private String currentUserId = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        barraSuperiorHome = findViewById(R.id.barraSuperiorHome);
        ivPerfilPropio = findViewById(R.id.ivPerfilPropio);
        etBuscarEnHome = findViewById(R.id.etBuscarEnHome);
        contenedorTabsBusquedaHome = findViewById(R.id.contenedorTabsBusquedaHome);
        tabBuscarContactos = findViewById(R.id.tabBuscarContactos);
        tabBuscarMensajes = findViewById(R.id.tabBuscarMensajes);
        tvEstadoHome = findViewById(R.id.tvEstadoHome);
        rvConversaciones = findViewById(R.id.rvConversaciones);
        rvResultadosBusqueda = findViewById(R.id.rvResultadosBusqueda);
        rvResultadosMensajes = findViewById(R.id.rvResultadosMensajes);
        fabDirectorio = findViewById(R.id.fabDirectorio);

        configurarInsetsBarraSuperior();

        JSONObject sesion = SessionManager.obtenerSesion(this);

        if (sesion == null) {
            regresarLogin();
            return;
        }

        accessToken = sesion.optString("access_token", "");

        if (accessToken.isEmpty()) {
            regresarLogin();
            return;
        }

        verificarPermisoNotificaciones();

        conversationRepository = new ConversationRepository();
        messageRepository = new MessageRepository();

        rvConversaciones.setLayoutManager(new LinearLayoutManager(this));
        rvResultadosBusqueda.setLayoutManager(new LinearLayoutManager(this));
        rvResultadosMensajes.setLayoutManager(new LinearLayoutManager(this));

        busquedaContactoAdapter = new UsuarioAdapter(
                this,
                this::iniciarConversacionConContacto
        );

        rvResultadosBusqueda.setAdapter(busquedaContactoAdapter);

        ivPerfilPropio.setOnClickListener(this::mostrarMenuPerfil);

        fabDirectorio.setOnClickListener(v -> {
            Intent intent = new Intent(
                    HomeActivity.this,
                    DirectorioActivity.class
            );
            startActivity(intent);
        });

        configurarTabsBusqueda();
        configurarBuscador();
        inicializarUsuario();
    }

    private void configurarTabsBusqueda() {
        tabBuscarContactos.setOnClickListener(v -> {
            if (!buscandoMensajes) return;
            buscandoMensajes = false;
            actualizarEstiloTabsBusqueda();
            ejecutarBusquedaSegunModo(etBuscarEnHome.getText().toString().trim());
        });

        tabBuscarMensajes.setOnClickListener(v -> {
            if (buscandoMensajes) return;
            buscandoMensajes = true;
            actualizarEstiloTabsBusqueda();
            ejecutarBusquedaSegunModo(etBuscarEnHome.getText().toString().trim());
        });
    }

    private void actualizarEstiloTabsBusqueda() {
        if (buscandoMensajes) {
            tabBuscarContactos.setBackgroundColor(Color.parseColor("#1B439B"));
            tabBuscarContactos.setTextColor(Color.parseColor("#DCE8FF"));
            tabBuscarMensajes.setBackgroundColor(Color.WHITE);
            tabBuscarMensajes.setTextColor(Color.parseColor("#2457C5"));
            rvResultadosBusqueda.setVisibility(View.GONE);
            rvResultadosMensajes.setVisibility(View.VISIBLE);
        } else {
            tabBuscarContactos.setBackgroundColor(Color.WHITE);
            tabBuscarContactos.setTextColor(Color.parseColor("#2457C5"));
            tabBuscarMensajes.setBackgroundColor(Color.parseColor("#1B439B"));
            tabBuscarMensajes.setTextColor(Color.parseColor("#DCE8FF"));
            rvResultadosMensajes.setVisibility(View.GONE);
            rvResultadosBusqueda.setVisibility(View.VISIBLE);
        }
    }

    private void verificarPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void configurarInsetsBarraSuperior() {
        if (barraSuperiorHome == null) {
            return;
        }

        final int paddingLeftOriginal = barraSuperiorHome.getPaddingLeft();
        final int paddingTopOriginal = barraSuperiorHome.getPaddingTop();
        final int paddingRightOriginal = barraSuperiorHome.getPaddingRight();
        final int paddingBottomOriginal = barraSuperiorHome.getPaddingBottom();

        final int margenExtraTopPx = (int) (
                8 * getResources().getDisplayMetrics().density
        );

        ViewCompat.setOnApplyWindowInsetsListener(barraSuperiorHome, (v, insets) -> {
            Insets systemBars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
            );

            v.setPadding(
                    paddingLeftOriginal,
                    paddingTopOriginal + systemBars.top + margenExtraTopPx,
                    paddingRightOriginal,
                    paddingBottomOriginal
            );

            return insets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();

        marcarPendientesComoEntregados();

        if (currentUserId != null && !accessToken.isEmpty()) {
            cargarPerfilPropio();

            if (etBuscarEnHome.getText().toString().trim().isEmpty()) {
                cargarConversaciones();
            }
        }
    }

    private void marcarPendientesComoEntregados() {
        if (accessToken == null || accessToken.isEmpty()) {
            return;
        }

        new Thread(() -> {
            try {
                RequestBody empty = RequestBody.create(
                        "{}",
                        MediaType.get("application/json; charset=utf-8")
                );

                Request request = new Request.Builder()
                        .url(BuildConfig.SUPABASE_URL + "/rest/v1/rpc/mark_all_pending_delivered")
                        .post(empty)
                        .addHeader("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                        .addHeader("Authorization", "Bearer " + accessToken)
                        .addHeader("Content-Type", "application/json")
                        .build();

                new OkHttpClient()
                        .newCall(request)
                        .execute()
                        .close();
            } catch (Exception ignored) {
            }
        }).start();
    }

    @Override
    protected void onStop() {
        actualizarUltimaConexionUsuario();
        super.onStop();
    }

    private void actualizarUltimaConexionUsuario() {
        JSONObject sesion = SessionManager.obtenerSesion(this);

        if (sesion != null) {
            String token = sesion.optString("access_token", "");

            if (!token.isEmpty()) {
                new MessageRepository().updateMyLastSeen(token);
            }
        }
    }

    void inicializarUsuario() {
        tvEstadoHome.setText("Cargando conversaciones...");

        SupabaseProfileService.obtenerUsuarioActual(
                accessToken,
                new SupabaseProfileService.ResultadoCallback() {

                    @Override
                    public void onSuccess(String id) {
                        runOnUiThread(() -> {
                            currentUserId = id;

                            inicializarNotificacionesPush(accessToken, currentUserId);

                            conversacionAdapter = new ConversationAdapter(
                                    currentUserId,
                                    conversacion -> abrirChat(
                                            conversacion.getConversationId(),
                                            conversacion.getOtherDisplayName(),
                                            conversacion.getOtherAvatarUrl(),
                                            ""
                                    )
                            );
                            rvConversaciones.setAdapter(conversacionAdapter);

                            searchMessageAdapter = new SearchMessageAdapter(
                                    currentUserId,
                                    resultado -> {
                                        etBuscarEnHome.setText("");
                                        abrirChat(
                                                resultado.getConversationId(),
                                                resultado.getChatTitle(),
                                                "",
                                                resultado.getMessageId()
                                        );
                                    }
                            );
                            rvResultadosMensajes.setAdapter(searchMessageAdapter);

                            cargarPerfilPropio();
                            cargarConversaciones();
                        });
                    }

                    @Override
                    public void onError(String error) {
                        runOnUiThread(() ->
                                tvEstadoHome.setText("Error de sesión: " + error)
                        );
                    }
                }
        );
    }

    private void inicializarNotificacionesPush(String accessToken, String userId) {
        NotificationHelper.crearCanalNotificaciones(this);

        FirebaseMessaging.getInstance()
                .getToken()
                .addOnCompleteListener(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        return;
                    }

                    String fcmToken = task.getResult();
                    Log.d("FCM_TOKEN", "Token del dispositivo: " + fcmToken);

                    DeviceTokenRepository.guardarTokenLocal(this, fcmToken);

                    new DeviceTokenRepository().registrarTokenEnSupabase(
                            accessToken,
                            userId,
                            fcmToken
                    );
                });
    }

    private void cargarPerfilPropio() {
        if (currentUserId == null) {
            return;
        }

        SupabaseProfileService.consultarPerfil(
                accessToken,
                currentUserId,
                new SupabaseProfileService.PerfilCallback() {

                    @Override
                    public void onSuccess(String nombre, String avatarUrl) {
                        if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                            cargarFotografiaPerfil(avatarUrl);
                        } else {
                            runOnUiThread(() ->
                                    ivPerfilPropio.setImageResource(
                                            android.R.drawable.ic_menu_camera
                                    )
                            );
                        }
                    }

                    @Override
                    public void onError(String error) {
                    }
                }
        );
    }

    private void cargarFotografiaPerfil(String urlString) {
        avatarExecutor.execute(() -> {
            HttpURLConnection conexion = null;

            try {
                URL direccion = new URL(urlString);
                conexion = (HttpURLConnection) direccion.openConnection();
                conexion.setConnectTimeout(10000);
                conexion.setReadTimeout(10000);
                conexion.setRequestMethod("GET");

                try (InputStream entrada = conexion.getInputStream()) {
                    Bitmap bitmap = BitmapFactory.decodeStream(entrada);

                    if (bitmap != null) {
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                ivPerfilPropio.setImageBitmap(bitmap);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conexion != null) {
                    conexion.disconnect();
                }
            }
        });
    }

    private void mostrarMenuPerfil(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, "Editar perfil");
        popup.getMenu().add(0, 2, 1, "Cerrar sesión");

        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                startActivity(new Intent(HomeActivity.this, EditarPerfilActivity.class));
                return true;
            } else if (item.getItemId() == 2) {
                cerrarSesion();
                return true;
            }
            return false;
        });

        popup.show();
    }

    private void configurarBuscador() {
        etBuscarEnHome.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (busquedaPendiente != null) {
                    handler.removeCallbacks(busquedaPendiente);
                }

                String termino = s.toString().trim();

                if (termino.isEmpty()) {
                    contenedorTabsBusquedaHome.setVisibility(View.GONE);
                    rvResultadosBusqueda.setVisibility(View.GONE);
                    rvResultadosMensajes.setVisibility(View.GONE);
                    rvConversaciones.setVisibility(View.VISIBLE);
                    tvEstadoHome.setText("Chats recientes");
                    cargarConversaciones();
                    return;
                }

                contenedorTabsBusquedaHome.setVisibility(View.VISIBLE);
                rvConversaciones.setVisibility(View.GONE);
                actualizarEstiloTabsBusqueda();

                busquedaPendiente = () -> ejecutarBusquedaSegunModo(termino);
                handler.postDelayed(busquedaPendiente, 350);
            }
        });
    }

    private void ejecutarBusquedaSegunModo(String termino) {
        if (termino.isEmpty()) return;
        if (buscandoMensajes) {
            buscarMensajesGlobalmente(termino);
        } else {
            buscarContactos(termino);
        }
    }

    private void buscarMensajesGlobalmente(String termino) {
        if (currentUserId == null || searchMessageAdapter == null) {
            return;
        }
        if (termino.length() < 2) {
            searchMessageAdapter.actualizarResultados(new ArrayList<>(), termino);
            tvEstadoHome.setText("Escribe al menos 2 caracteres para buscar mensajes");
            return;
        }

        final int solicitudActual = ++numeroSolicitud;
        tvEstadoHome.setText("Buscando mensajes...");

        messageRepository.searchMessages(
                accessToken,
                termino,
                new MessageRepository.SearchMessagesCallback() {
                    @Override
                    public void onSuccess(List<SearchMessageResult> results) {
                        if (solicitudActual != numeroSolicitud || isFinishing() || isDestroyed()) {
                            return;
                        }
                        searchMessageAdapter.actualizarResultados(results, termino);
                        if (results.isEmpty()) {
                            tvEstadoHome.setText("Sin mensajes con \"" + termino + "\"");
                        } else {
                            tvEstadoHome.setText("Mensajes encontrados (" + results.size() + ")");
                        }
                    }

                    @Override
                    public void onError(String errorMessage) {
                        if (solicitudActual != numeroSolicitud || isFinishing() || isDestroyed()) {
                            return;
                        }
                        tvEstadoHome.setText("Error al buscar mensajes: " + errorMessage);
                    }
                }
        );
    }

    private void buscarContactos(String termino) {
        if (currentUserId == null) {
            return;
        }

        final int solicitudActual = ++numeroSolicitud;
        tvEstadoHome.setText("Buscando contactos...");

        SupabaseProfileService.consultarUsuarios(
                accessToken,
                currentUserId,
                termino,
                new SupabaseProfileService.UsuariosCallback() {

                    @Override
                    public void onSuccess(ArrayList<Usuario> usuarios) {
                        runOnUiThread(() -> {
                            if (solicitudActual != numeroSolicitud
                                    || isFinishing()
                                    || isDestroyed()) {
                                return;
                            }

                            busquedaContactoAdapter.actualizarLista(usuarios);

                            if (usuarios.isEmpty()) {
                                tvEstadoHome.setText(
                                        "No se encontraron contactos con \"" + termino + "\""
                                );
                            } else {
                                tvEstadoHome.setText(
                                        "Contactos (" + usuarios.size() + ") — Toca para chatear"
                                );
                            }
                        });
                    }

                    @Override
                    public void onError(String error) {
                        runOnUiThread(() -> {
                            if (solicitudActual != numeroSolicitud
                                    || isFinishing()
                                    || isDestroyed()) {
                                return;
                            }

                            tvEstadoHome.setText("Error al buscar: " + error);
                        });
                    }
                }
        );
    }

    private void iniciarConversacionConContacto(Usuario contacto) {
        if (contacto == null || contacto.getId() == null || contacto.getId().isEmpty()) {
            Toast.makeText(this, "Contacto inválido.", Toast.LENGTH_SHORT).show();
            return;
        }

        tvEstadoHome.setText("Preparando conversación con " + contacto.getDisplayName() + "...");

        conversationRepository.getOrCreateDirectConversation(
                accessToken,
                contacto.getId(),
                new ConversationRepository.CreateConversationCallback() {

                    @Override
                    public void onSuccess(String conversationId) {
                        etBuscarEnHome.setText("");
                        abrirChat(
                                conversationId,
                                contacto.getDisplayName(),
                                contacto.getAvatarUrl(),
                                ""
                        );
                    }

                    @Override
                    public void onError(String errorMessage) {
                        tvEstadoHome.setText("Error al crear conversación: " + errorMessage);
                        Toast.makeText(HomeActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void cargarConversaciones() {
        if (conversacionAdapter == null) {
            return;
        }

        conversationRepository.fetchUserConversations(
                accessToken,
                new ConversationRepository.FetchConversationsCallback() {

                    @Override
                    public void onSuccess(List<ConversationItem> conversaciones) {
                        conversacionAdapter.actualizarLista(conversaciones);

                        if (conversaciones.isEmpty()) {
                            tvEstadoHome.setText(
                                    "Aún no tienes chats. Busca un contacto arriba o abre el directorio."
                            );
                        } else {
                            tvEstadoHome.setText(
                                    "Chats recientes (" + conversaciones.size() + ")"
                            );
                        }
                    }

                    @Override
                    public void onError(String errorMessage) {
                        tvEstadoHome.setText("Error al cargar chats: " + errorMessage);
                    }
                }
        );
    }

    private void abrirChat(
            String conversationId,
            String otherUserName,
            String otherUserAvatar,
            String targetMessageId
    ) {
        if (conversationId == null || conversationId.trim().isEmpty()) {
            Toast.makeText(this, "No se pudo abrir la conversación.", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(HomeActivity.this, ChatActivity.class);
        intent.putExtra(ChatActivity.EXTRA_CONVERSATION_ID, conversationId);
        intent.putExtra(ChatActivity.EXTRA_OTHER_USER_NAME, otherUserName);
        intent.putExtra(ChatActivity.EXTRA_OTHER_USER_AVATAR, otherUserAvatar);
        if (targetMessageId != null && !targetMessageId.isEmpty()) {
            intent.putExtra(ChatActivity.EXTRA_TARGET_MESSAGE_ID, targetMessageId);
        }
        startActivity(intent);
    }

    private void cerrarSesion() {
        JSONObject sesion = SessionManager.obtenerSesion(this);
        String tokenRevocacion = accessToken;

        if (sesion != null && !sesion.optString("access_token", "").isEmpty()) {
            tokenRevocacion = sesion.optString("access_token", "");
        }

        SessionManager.borrarSesion(this);
        regresarLogin();

        Toast.makeText(this, "Sesión cerrada en este dispositivo.", Toast.LENGTH_SHORT).show();

        if (!tokenRevocacion.isEmpty()) {
            SupabaseAuthService.cerrarSesion(
                    tokenRevocacion,
                    new SupabaseAuthService.AuthCallback() {

                        @Override
                        public void onSuccess(JSONObject response) {
                        }

                        @Override
                        public void onError(String message) {
                            runOnUiThread(() -> Toast.makeText(
                                    HomeActivity.this,
                                    "La sesión se cerró localmente, pero no se pudo confirmar la revocación en Supabase.",
                                    Toast.LENGTH_LONG
                            ).show());
                        }
                    }
            );
        }
    }

    private void regresarLogin() {
        Intent intent = new Intent(HomeActivity.this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (busquedaPendiente != null) {
            handler.removeCallbacks(busquedaPendiente);
        }
        avatarExecutor.shutdownNow();
        super.onDestroy();
    }
}
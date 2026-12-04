package com.example.fakesapp;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ChatActivity extends AppCompatActivity {

    public static final String EXTRA_CONVERSATION_ID = "conversation_id";
    public static final String EXTRA_OTHER_USER_NAME = "other_user_name";
    public static final String EXTRA_OTHER_USER_AVATAR = "other_user_avatar";
    public static final String EXTRA_TARGET_MESSAGE_ID = "target_message_id";
    public static String activeConversationId = "";

    private static final long TYPING_STOP_DELAY_MS = 1500L;

    private View barraSuperiorChat;
    private View barraInferiorChat;
    private ImageButton btnVolverChat;
    private ImageView ivAvatarContactoChat;
    private TextView tvNombreContactoChat;
    private TextView tvEstadoChat;
    private ImageButton btnInfoGrupo;
    private ImageButton btnBuscarChat;

    private View barraBusquedaChat;
    private EditText etBuscarEnChat;
    private TextView tvContadorBusquedaChat;
    private ImageButton btnBusquedaAnterior;
    private ImageButton btnBusquedaSiguiente;
    private ImageButton btnCerrarBusquedaChat;

    private RecyclerView rvMensajes;
    private EditText etMensaje;
    private ImageButton btnEnviarMensaje;
    private ImageButton btnAdjuntarImagen;

    private MessageRepository messageRepository;
    private MessageAdapter messageAdapter;

    private final ExecutorService avatarExecutor = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<String> seleccionarImagenLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.GetContent(),
                    uri -> {
                        if (uri != null) {
                            enviarImagenSeleccionada(uri);
                        }
                    }
            );
    private Runnable stopTypingRunnable;

    private String accessToken = "";
    private String currentUserId = null;
    private String conversationId = "";
    private String otherUserName = "Chat";
    private String otherUserAvatar = "";
    private String otherUserLastSeenIso = "";
    private String targetMessageId = "";

    private boolean isGroupChat = false;
    private String groupMembersSubtitle = "";

    private List<Integer> matchingPositions = new ArrayList<>();
    private int currentMatchIndex = -1;

    private boolean enviando = false;
    private boolean estaEscribiendoLocal = false;
    private boolean peerTyping = false;
    private boolean peerOnline = false;
    private boolean historialCargado = false;
    private boolean isActivityVisible = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        barraSuperiorChat = findViewById(R.id.barraSuperiorChat);
        barraInferiorChat = findViewById(R.id.barraInferiorChat);
        btnVolverChat = findViewById(R.id.btnVolverChat);
        ivAvatarContactoChat = findViewById(R.id.ivAvatarContactoChat);
        tvNombreContactoChat = findViewById(R.id.tvNombreContactoChat);
        tvEstadoChat = findViewById(R.id.tvEstadoChat);
        btnInfoGrupo = findViewById(R.id.btnInfoGrupo);
        btnBuscarChat = findViewById(R.id.btnBuscarChat);

        barraBusquedaChat = findViewById(R.id.barraBusquedaChat);
        etBuscarEnChat = findViewById(R.id.etBuscarEnChat);
        tvContadorBusquedaChat = findViewById(R.id.tvContadorBusquedaChat);
        btnBusquedaAnterior = findViewById(R.id.btnBusquedaAnterior);
        btnBusquedaSiguiente = findViewById(R.id.btnBusquedaSiguiente);
        btnCerrarBusquedaChat = findViewById(R.id.btnCerrarBusquedaChat);

        rvMensajes = findViewById(R.id.rvMensajes);
        etMensaje = findViewById(R.id.etMensaje);
        btnEnviarMensaje = findViewById(R.id.btnEnviarMensaje);
        btnAdjuntarImagen = findViewById(R.id.btnAdjuntarImagen);

        if (btnAdjuntarImagen != null) {
            btnAdjuntarImagen.setOnClickListener(v -> {
                if (!enviando) {
                    seleccionarImagenLauncher.launch("image/*");
                }
            });
        }

        if (btnInfoGrupo != null) {
            btnInfoGrupo.setOnClickListener(v -> abrirPantallaIntegrantesGrupo());
        }

        configurarInsets();
        configurarBarraBusqueda();

        conversationId = getIntent().getStringExtra(EXTRA_CONVERSATION_ID);
        if (conversationId == null) {
            conversationId = "";
        }

        otherUserName = getIntent().getStringExtra(EXTRA_OTHER_USER_NAME);
        if (otherUserName == null || otherUserName.trim().isEmpty()) {
            otherUserName = "Chat";
        }

        otherUserAvatar = getIntent().getStringExtra(EXTRA_OTHER_USER_AVATAR);
        if (otherUserAvatar == null) {
            otherUserAvatar = "";
        }

        targetMessageId = getIntent().getStringExtra(EXTRA_TARGET_MESSAGE_ID);
        if (targetMessageId == null) {
            targetMessageId = "";
        }

        tvNombreContactoChat.setText(otherUserName);
        btnVolverChat.setOnClickListener(v -> finish());

        if (!otherUserAvatar.trim().isEmpty()) {
            cargarAvatarContacto(otherUserAvatar);
        }

        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        layoutManager.setStackFromEnd(true);
        rvMensajes.setLayoutManager(layoutManager);
        rvMensajes.setItemViewCacheSize(24);
        rvMensajes.setDrawingCacheEnabled(true);
        rvMensajes.setDrawingCacheQuality(View.DRAWING_CACHE_QUALITY_HIGH);

        messageRepository = new MessageRepository();

        JSONObject sesion = SessionManager.obtenerSesion(this);
        if (sesion == null) {
            tvEstadoChat.setText("Sin sesión activa");
            btnEnviarMensaje.setEnabled(false);
            return;
        }

        accessToken = sesion.optString("access_token", "");
        if (accessToken.isEmpty()) {
            tvEstadoChat.setText("Token de sesión no disponible");
            btnEnviarMensaje.setEnabled(false);
            return;
        }

        btnEnviarMensaje.setOnClickListener(v -> intentarEnviarMensaje());
        configurarDetectorEscritura();

        inicializarUsuarioYMensajes();
    }

    private void configurarBarraBusqueda() {
        btnBuscarChat.setOnClickListener(v -> abrirBarraBusqueda());
        btnCerrarBusquedaChat.setOnClickListener(v -> cerrarBarraBusqueda());

        btnBusquedaAnterior.setOnClickListener(v -> navegarCoincidencia(-1));
        btnBusquedaSiguiente.setOnClickListener(v -> navegarCoincidencia(1));

        etBuscarEnChat.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                ejecutarBusquedaEnChat(s != null ? s.toString() : "");
            }
        });
    }

    private void abrirBarraBusqueda() {
        barraBusquedaChat.setVisibility(View.VISIBLE);
        etBuscarEnChat.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(etBuscarEnChat, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void cerrarBarraBusqueda() {
        barraBusquedaChat.setVisibility(View.GONE);
        etBuscarEnChat.setText("");
        matchingPositions.clear();
        currentMatchIndex = -1;
        tvContadorBusquedaChat.setText("0/0");
        if (messageAdapter != null) {
            messageAdapter.setSearchQuery("");
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(etBuscarEnChat.getWindowToken(), 0);
        }
    }

    private void ejecutarBusquedaEnChat(String query) {
        if (messageAdapter == null) {
            return;
        }
        matchingPositions = messageAdapter.setSearchQuery(query);
        if (matchingPositions.isEmpty()) {
            currentMatchIndex = -1;
            tvContadorBusquedaChat.setText("0/0");
        } else {
            currentMatchIndex = matchingPositions.size() - 1;
            actualizarContadorYDesplazar();
        }
    }

    private void navegarCoincidencia(int delta) {
        if (matchingPositions.isEmpty()) {
            return;
        }
        int total = matchingPositions.size();
        currentMatchIndex = (currentMatchIndex + delta + total) % total;
        actualizarContadorYDesplazar();
    }

    private void actualizarContadorYDesplazar() {
        if (currentMatchIndex < 0 || currentMatchIndex >= matchingPositions.size()) {
            return;
        }
        int pos = matchingPositions.get(currentMatchIndex);
        tvContadorBusquedaChat.setText((currentMatchIndex + 1) + "/" + matchingPositions.size());
        rvMensajes.scrollToPosition(pos);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);

        String nuevoConversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID);
        if (nuevoConversationId == null || nuevoConversationId.trim().isEmpty()) {
            return;
        }

        targetMessageId = intent.getStringExtra(EXTRA_TARGET_MESSAGE_ID);
        if (targetMessageId == null) {
            targetMessageId = "";
        }

        if (nuevoConversationId.equals(conversationId)) {
            if (!targetMessageId.isEmpty() && messageAdapter != null) {
                desplazarAMensajeObjetivo(messageAdapter, null);
            }
            return;
        }

        cerrarBarraBusqueda();
        detenerEstadoEscrituraLocal();
        if (messageRepository != null) {
            messageRepository.disconnectRealtime();
        }

        conversationId = nuevoConversationId;
        activeConversationId = conversationId;
        otherUserName = intent.getStringExtra(EXTRA_OTHER_USER_NAME);
        if (otherUserName == null || otherUserName.trim().isEmpty()) {
            otherUserName = "Chat";
        }
        otherUserAvatar = intent.getStringExtra(EXTRA_OTHER_USER_AVATAR);
        if (otherUserAvatar == null) {
            otherUserAvatar = "";
        }

        historialCargado = false;
        peerTyping = false;
        peerOnline = false;
        isGroupChat = false;
        groupMembersSubtitle = "";
        otherUserLastSeenIso = "";

        if (btnInfoGrupo != null) {
            btnInfoGrupo.setVisibility(View.GONE);
        }

        tvNombreContactoChat.setText(otherUserName);
        ivAvatarContactoChat.setImageResource(android.R.drawable.ic_menu_camera);
        if (!otherUserAvatar.trim().isEmpty()) {
            cargarAvatarContacto(otherUserAvatar);
        }

        if (currentUserId != null && !currentUserId.isEmpty()) {
            cargarMiembrosConversacion();
            cargarMensajes();
            cargarUltimaConexionContacto();
            conectarTiempoReal();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        isActivityVisible = true;
        activeConversationId = conversationId != null ? conversationId : "";

        if (!accessToken.isEmpty() && messageRepository != null) {
            messageRepository.updateMyLastSeen(accessToken);
        }

        if (historialCargado && currentUserId != null && !currentUserId.isEmpty() && !conversationId.isEmpty()) {
            conectarTiempoReal();
            cargarUltimaConexionContacto();
            messageRepository.markMessagesAsRead(accessToken, conversationId, currentUserId);
        }
    }

    @Override
    protected void onStop() {
        isActivityVisible = false;
        activeConversationId = "";

        detenerEstadoEscrituraLocal();

        if (!accessToken.isEmpty() && messageRepository != null) {
            messageRepository.updateMyLastSeen(accessToken);
        }

        if (messageRepository != null) {
            messageRepository.disconnectRealtime();
        }
        peerTyping = false;
        peerOnline = false;
        super.onStop();
    }

    private void configurarInsets() {
        if (barraSuperiorChat != null) {
            final int left = barraSuperiorChat.getPaddingLeft();
            final int top = barraSuperiorChat.getPaddingTop();
            final int right = barraSuperiorChat.getPaddingRight();
            final int bottom = barraSuperiorChat.getPaddingBottom();

            ViewCompat.setOnApplyWindowInsetsListener(barraSuperiorChat, (v, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(left, top + bars.top, right, bottom);
                return insets;
            });
        }

        if (barraInferiorChat != null) {
            final int left = barraInferiorChat.getPaddingLeft();
            final int top = barraInferiorChat.getPaddingTop();
            final int right = barraInferiorChat.getPaddingRight();
            final int bottom = barraInferiorChat.getPaddingBottom();

            ViewCompat.setOnApplyWindowInsetsListener(barraInferiorChat, (v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime()
                );
                v.setPadding(left, top, right, bottom + bars.bottom);
                return insets;
            });
        }
    }

    private void configurarDetectorEscritura() {
        stopTypingRunnable = () -> {
            if (estaEscribiendoLocal) {
                estaEscribiendoLocal = false;
                messageRepository.sendTypingStatus(false);
            }
        };

        etMensaje.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (currentUserId == null || conversationId.isEmpty()) {
                    return;
                }

                uiHandler.removeCallbacks(stopTypingRunnable);

                boolean tieneTexto = s != null && !s.toString().trim().isEmpty();
                if (tieneTexto) {
                    if (!estaEscribiendoLocal) {
                        estaEscribiendoLocal = true;
                        messageRepository.sendTypingStatus(true);
                    }
                    uiHandler.postDelayed(stopTypingRunnable, TYPING_STOP_DELAY_MS);
                } else if (estaEscribiendoLocal) {
                    estaEscribiendoLocal = false;
                    messageRepository.sendTypingStatus(false);
                }
            }
        });
    }

    private void detenerEstadoEscrituraLocal() {
        uiHandler.removeCallbacks(stopTypingRunnable);
        if (estaEscribiendoLocal) {
            estaEscribiendoLocal = false;
            if (messageRepository != null) {
                messageRepository.sendTypingStatus(false);
            }
        }
    }

    private void mostrarDialogoEliminarMensaje(MessageItem mensaje) {
        if (mensaje == null || mensaje.getId() == null || mensaje.isDeleted()) {
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Eliminar mensaje")
                .setMessage("¿Deseas eliminar este mensaje para todos?")
                .setPositiveButton("Eliminar para todos", (dialog, which) -> {
                    messageRepository.deleteMessageForEveryone(
                            accessToken,
                            mensaje.getId(),
                            new MessageRepository.DeleteMessageCallback() {
                                @Override
                                public void onSuccess() {
                                    if (messageAdapter != null) {
                                        messageAdapter.marcarMensajeComoEliminado(mensaje.getId());
                                    }
                                }

                                @Override
                                public void onError(String errorMessage) {
                                    Toast.makeText(ChatActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                                }
                            }
                    );
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void inicializarUsuarioYMensajes() {
        tvEstadoChat.setText("Conectando...");

        SupabaseProfileService.obtenerUsuarioActual(
                accessToken,
                new SupabaseProfileService.ResultadoCallback() {
                    @Override
                    public void onSuccess(String id) {
                        runOnUiThread(() -> {
                            currentUserId = id;
                            messageAdapter = new MessageAdapter(currentUserId);
                            messageAdapter.setOnMessageLongClickListener(ChatActivity.this::mostrarDialogoEliminarMensaje);
                            rvMensajes.setAdapter(messageAdapter);
                            cargarMiembrosConversacion();
                            cargarMensajes();
                            cargarUltimaConexionContacto();
                            conectarTiempoReal();
                        });
                    }

                    @Override
                    public void onError(String error) {
                        runOnUiThread(() -> tvEstadoChat.setText("Error: " + error));
                    }
                }
        );
    }

    private void cargarMiembrosConversacion() {
        if (messageRepository == null || currentUserId == null || conversationId.isEmpty()) {
            return;
        }
        messageRepository.fetchConversationMembers(
                accessToken,
                conversationId,
                currentUserId,
                new MessageRepository.GroupMembersCallback() {
                    @Override
                    public void onSuccess(
                            boolean isGroup,
                            List<String> memberNames,
                            Map<String, String> memberNamesMap,
                            Map<String, String> memberAvatarsMap,
                            ArrayList<Usuario> membersList
                    ) {
                        isGroupChat = isGroup;
                        if (btnInfoGrupo != null) {
                            btnInfoGrupo.setVisibility(isGroup ? View.VISIBLE : View.GONE);
                        }

                        if (messageAdapter != null) {
                            messageAdapter.setGroupInfo(isGroup, memberNamesMap, memberAvatarsMap);
                        }
                        if (isGroup && memberNames != null && !memberNames.isEmpty()) {
                            groupMembersSubtitle = TextUtils.join(", ", memberNames);
                            actualizarTextoEstadoContacto();
                        }
                    }

                    @Override
                    public void onError(String errorMessage) {
                    }
                }
        );
    }

    private void conectarTiempoReal() {
        if (messageRepository == null || currentUserId == null || conversationId.isEmpty()) {
            return;
        }

        messageRepository.connectRealtime(
                accessToken,
                conversationId,
                currentUserId,
                new MessageRepository.RealtimeChatCallback() {
                    @Override
                    public void onNewMessage(MessageItem message) {
                        if (messageAdapter != null && message != null) {
                            boolean agregado = messageAdapter.agregarMensaje(message);
                            if (agregado) {
                                if (barraBusquedaChat.getVisibility() == View.VISIBLE) {
                                    String filtro = etBuscarEnChat.getText().toString();
                                    if (!filtro.trim().isEmpty()) {
                                        matchingPositions = messageAdapter.getMatchingPositions();
                                        if (!matchingPositions.isEmpty()) {
                                            tvContadorBusquedaChat.setText(
                                                    (currentMatchIndex + 1) + "/" + matchingPositions.size()
                                            );
                                        }
                                    }
                                } else {
                                    rvMensajes.scrollToPosition(messageAdapter.getItemCount() - 1);
                                }
                            }

                            if (!message.isSentByMe(currentUserId)
                                    && message.getId() != null
                                    && !message.getId().isEmpty()) {
                                String nuevoEstado = isActivityVisible
                                        ? MessageItem.STATUS_READ
                                        : MessageItem.STATUS_DELIVERED;
                                messageRepository.markSingleMessageStatus(
                                        accessToken,
                                        message.getId(),
                                        currentUserId,
                                        nuevoEstado
                                );
                            }
                        }
                    }

                    @Override
                    public void onMessageStatusUpdated(String messageId, String newStatus) {
                        if (messageAdapter != null) {
                            messageAdapter.actualizarEstadoMensaje(messageId, newStatus);
                        }
                    }

                    @Override
                    public void onPeerTypingChanged(boolean isTyping) {
                        peerTyping = isTyping;
                        actualizarTextoEstadoContacto();
                    }

                    @Override
                    public void onPeerPresenceChanged(boolean isOnline) {
                        peerOnline = isOnline;
                        if (!isOnline) {
                            peerTyping = false;
                            cargarUltimaConexionContacto();
                        }
                        actualizarTextoEstadoContacto();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        Toast.makeText(ChatActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }

                    @Override
                    public void onMessageDeleted(String messageId) {
                        if (messageAdapter != null) {
                            messageAdapter.marcarMensajeComoEliminado(messageId);
                        }
                    }
                }
        );
    }

    private void cargarUltimaConexionContacto() {
        if (messageRepository == null || currentUserId == null || conversationId.isEmpty()) {
            return;
        }

        messageRepository.fetchOtherUserLastSeen(
                accessToken,
                conversationId,
                currentUserId,
                new MessageRepository.LastSeenCallback() {
                    @Override
                    public void onSuccess(String lastSeenIso) {
                        otherUserLastSeenIso = lastSeenIso != null ? lastSeenIso : "";
                        actualizarTextoEstadoContacto();
                    }

                    @Override
                    public void onError(String errorMessage) {
                    }
                }
        );
    }

    private void actualizarTextoEstadoContacto() {
        if (peerTyping) {
            tvEstadoChat.setText("Escribiendo...");
        } else if (isGroupChat) {
            tvEstadoChat.setText(!groupMembersSubtitle.isEmpty() ? groupMembersSubtitle : "Grupo");
        } else if (peerOnline) {
            tvEstadoChat.setText("En línea");
        } else if (historialCargado) {
            String textoUltimaVez = formatearUltimaConexion(otherUserLastSeenIso);
            tvEstadoChat.setText(textoUltimaVez);
        }
    }

    private String formatearUltimaConexion(String isoDate) {
        if (isoDate == null || isoDate.trim().isEmpty()) {
            return "Desconectado";
        }

        String[] patrones = {
                "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
        };

        Date fecha = null;
        for (String patron : patrones) {
            try {
                SimpleDateFormat parser = new SimpleDateFormat(patron, Locale.US);
                if (patron.endsWith("'Z'")) {
                    parser.setTimeZone(TimeZone.getTimeZone("UTC"));
                }
                fecha = parser.parse(isoDate.trim());
                if (fecha != null) {
                    break;
                }
            } catch (Exception ignored) {
            }
        }

        if (fecha == null) {
            return "Desconectado";
        }

        Calendar calFecha = Calendar.getInstance();
        calFecha.setTime(fecha);

        Calendar calHoy = Calendar.getInstance();
        Calendar calAyer = Calendar.getInstance();
        calAyer.add(Calendar.DAY_OF_YEAR, -1);

        SimpleDateFormat formatoHora = new SimpleDateFormat("HH:mm", Locale.getDefault());
        String horaStr = formatoHora.format(fecha);

        boolean esHoy = calFecha.get(Calendar.YEAR) == calHoy.get(Calendar.YEAR)
                && calFecha.get(Calendar.DAY_OF_YEAR) == calHoy.get(Calendar.DAY_OF_YEAR);

        boolean esAyer = calFecha.get(Calendar.YEAR) == calAyer.get(Calendar.YEAR)
                && calFecha.get(Calendar.DAY_OF_YEAR) == calAyer.get(Calendar.DAY_OF_YEAR);

        if (esHoy) {
            return "Últ. vez hoy a las " + horaStr;
        } else if (esAyer) {
            return "Últ. vez ayer a las " + horaStr;
        } else {
            SimpleDateFormat formatoFecha = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());
            return "Últ. vez " + formatoFecha.format(fecha) + " " + horaStr;
        }
    }

    private void cargarMensajes() {
        if (messageAdapter == null) {
            return;
        }

        tvEstadoChat.setText("Cargando mensajes...");

        messageRepository.fetchMessages(
                accessToken,
                conversationId,
                new MessageRepository.FetchMessagesCallback() {
                    @Override
                    public void onSuccess(List<MessageItem> messages) {
                        historialCargado = true;
                        messageAdapter.actualizarMensajes(messages);
                        if (!messages.isEmpty()) {
                            if (!targetMessageId.isEmpty()) {
                                desplazarAMensajeObjetivo(messageAdapter, messages);
                            } else {
                                rvMensajes.scrollToPosition(messageAdapter.getItemCount() - 1);
                            }
                        }
                        messageRepository.markMessagesAsRead(accessToken, conversationId, currentUserId);
                        actualizarTextoEstadoContacto();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        tvEstadoChat.setText("Error al cargar historial");
                        Toast.makeText(ChatActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void desplazarAMensajeObjetivo(MessageAdapter adapter, List<MessageItem> messages) {
        int targetPos = -1;
        if (messages != null) {
            for (int i = 0; i < messages.size(); i++) {
                if (targetMessageId.equals(messages.get(i).getId())) {
                    targetPos = i;
                    break;
                }
            }
        }
        targetMessageId = "";
        if (targetPos >= 0) {
            rvMensajes.scrollToPosition(targetPos);
        } else if (adapter.getItemCount() > 0) {
            rvMensajes.scrollToPosition(adapter.getItemCount() - 1);
        }
    }

    private void intentarEnviarMensaje() {
        if (enviando || currentUserId == null || currentUserId.isEmpty()) {
            return;
        }

        String texto = etMensaje.getText().toString().trim();
        if (texto.isEmpty()) {
            return;
        }

        enviando = true;
        btnEnviarMensaje.setEnabled(false);
        detenerEstadoEscrituraLocal();

        messageRepository.sendMessage(
                accessToken,
                conversationId,
                currentUserId,
                texto,
                new MessageRepository.SendMessageCallback() {
                    @Override
                    public void onSuccess(MessageItem sentMessage) {
                        enviando = false;
                        btnEnviarMensaje.setEnabled(true);
                        etMensaje.setText("");
                        if (messageAdapter != null && messageAdapter.agregarMensaje(sentMessage)) {
                            rvMensajes.scrollToPosition(messageAdapter.getItemCount() - 1);
                        }
                        actualizarTextoEstadoContacto();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        enviando = false;
                        btnEnviarMensaje.setEnabled(true);
                        Toast.makeText(ChatActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void cargarAvatarContacto(String urlString) {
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
                                ivAvatarContactoChat.setImageBitmap(bitmap);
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

    private void enviarImagenSeleccionada(Uri imageUri) {
        if (enviando || currentUserId == null || currentUserId.isEmpty() || conversationId.isEmpty()) {
            return;
        }

        enviando = true;
        btnEnviarMensaje.setEnabled(false);
        if (btnAdjuntarImagen != null) {
            btnAdjuntarImagen.setEnabled(false);
        }
        Toast.makeText(this, "Enviando imagen...", Toast.LENGTH_SHORT).show();

        messageRepository.sendImageMessage(
                this,
                accessToken,
                conversationId,
                currentUserId,
                imageUri,
                new MessageRepository.SendMessageCallback() {
                    @Override
                    public void onSuccess(MessageItem sentMessage) {
                        enviando = false;
                        btnEnviarMensaje.setEnabled(true);
                        if (btnAdjuntarImagen != null) {
                            btnAdjuntarImagen.setEnabled(true);
                        }
                        if (messageAdapter != null && messageAdapter.agregarMensaje(sentMessage)) {
                            rvMensajes.scrollToPosition(messageAdapter.getItemCount() - 1);
                        }
                    }

                    @Override
                    public void onError(String errorMessage) {
                        enviando = false;
                        btnEnviarMensaje.setEnabled(true);
                        if (btnAdjuntarImagen != null) {
                            btnAdjuntarImagen.setEnabled(true);
                        }
                        Toast.makeText(ChatActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void abrirPantallaIntegrantesGrupo() {
        if (!isGroupChat || conversationId.isEmpty()) {
            return;
        }
        Intent intent = new Intent(this, GroupMembersActivity.class);
        intent.putExtra(GroupMembersActivity.EXTRA_CONVERSATION_ID, conversationId);
        intent.putExtra(GroupMembersActivity.EXTRA_GROUP_NAME, otherUserName);
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        if (messageRepository != null) {
            messageRepository.disconnectRealtime();
        }
        if (messageAdapter != null) {
            messageAdapter.liberarRecursos();
        }
        avatarExecutor.shutdownNow();
        super.onDestroy();
    }
}
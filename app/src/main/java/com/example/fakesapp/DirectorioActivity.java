package com.example.fakesapp;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.ArrayList;

public class DirectorioActivity extends AppCompatActivity {

    private TextView tvTituloDirectorio;
    private Button btnModoGrupo;
    private EditText etBuscarUsuarios;
    private TextView tvEstadoDirectorio;
    private RecyclerView rvUsuarios;
    private Button btnConfirmarCrearGrupo;

    private UsuarioAdapter adapter;

    private String accessToken;
    private String userId;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable busquedaPendiente;
    private int numeroSolicitud = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_directorio);

        tvTituloDirectorio = findViewById(R.id.tvTituloDirectorio);
        btnModoGrupo = findViewById(R.id.btnModoGrupo);
        etBuscarUsuarios = findViewById(R.id.etBuscarUsuarios);
        tvEstadoDirectorio = findViewById(R.id.tvEstadoDirectorio);
        rvUsuarios = findViewById(R.id.rvUsuarios);
        btnConfirmarCrearGrupo = findViewById(R.id.btnConfirmarCrearGrupo);

        rvUsuarios.setLayoutManager(new LinearLayoutManager(this));

        adapter = new UsuarioAdapter(this, this::manejarClickUsuario);
        rvUsuarios.setAdapter(adapter);

        btnModoGrupo.setOnClickListener(v -> alternarModoGrupo());
        btnConfirmarCrearGrupo.setOnClickListener(v -> mostrarDialogoNombreGrupo());

        configurarBusqueda();
        obtenerSesionUsuario();
    }

    private void alternarModoGrupo() {
        boolean activar = !adapter.isModoSeleccionGrupo();
        adapter.setModoSeleccionGrupo(activar);

        if (activar) {
            tvTituloDirectorio.setText("Nuevo grupo");
            btnModoGrupo.setText("Cancelar");
            btnConfirmarCrearGrupo.setVisibility(View.VISIBLE);
            actualizarTextoBotonCrearGrupo();
        } else {
            tvTituloDirectorio.setText("Directorio de usuarios");
            btnModoGrupo.setText("Nuevo grupo");
            btnConfirmarCrearGrupo.setVisibility(View.GONE);
        }
    }

    private void actualizarTextoBotonCrearGrupo() {
        int total = adapter.getCantidadSeleccionados();
        btnConfirmarCrearGrupo.setText("Crear grupo (" + total + " seleccionados)");
        btnConfirmarCrearGrupo.setEnabled(total > 0);
    }

    private void manejarClickUsuario(Usuario usuario) {
        if (adapter.isModoSeleccionGrupo()) {
            adapter.toggleSeleccion(usuario.getId());
            actualizarTextoBotonCrearGrupo();
            return;
        }
        seleccionarDestinatario(usuario);
    }

    private void mostrarDialogoNombreGrupo() {
        ArrayList<String> miembrosSeleccionados = adapter.getIdsSeleccionados();
        if (miembrosSeleccionados.isEmpty()) {
            Toast.makeText(this, "Selecciona al menos un contacto", Toast.LENGTH_SHORT).show();
            return;
        }

        EditText inputNombreGrupo = new EditText(this);
        inputNombreGrupo.setHint("Nombre del grupo (ej. Proyecto Final)");
        inputNombreGrupo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        int paddingPx = (int) (16 * getResources().getDisplayMetrics().density);
        inputNombreGrupo.setPadding(paddingPx, paddingPx, paddingPx, paddingPx);

        new AlertDialog.Builder(this)
                .setTitle("Nombre del grupo")
                .setMessage("Participantes seleccionados: " + miembrosSeleccionados.size())
                .setView(inputNombreGrupo)
                .setNegativeButton("Cancelar", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("Crear", (dialog, which) -> {
                    String titulo = inputNombreGrupo.getText().toString().trim();
                    if (titulo.isEmpty()) {
                        Toast.makeText(this, "Escribe un nombre para el grupo", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    crearGrupoEnSupabase(titulo, miembrosSeleccionados);
                })
                .show();
    }

    private void crearGrupoEnSupabase(String tituloGrupo, ArrayList<String> miembros) {
        if (accessToken == null || accessToken.isEmpty()) {
            tvEstadoDirectorio.setText("Error: no hay token de sesión activo.");
            return;
        }

        btnConfirmarCrearGrupo.setEnabled(false);
        tvEstadoDirectorio.setText("Creando grupo \"" + tituloGrupo + "\"...");

        ConversationRepository repository = new ConversationRepository();
        repository.createGroupConversation(
                accessToken,
                tituloGrupo,
                miembros,
                new ConversationRepository.CreateConversationCallback() {
                    @Override
                    public void onSuccess(String conversationId) {
                        btnConfirmarCrearGrupo.setEnabled(true);
                        abrirChat(conversationId, tituloGrupo, "");
                    }

                    @Override
                    public void onError(String errorMessage) {
                        btnConfirmarCrearGrupo.setEnabled(true);
                        tvEstadoDirectorio.setText("Error al crear grupo: " + errorMessage);
                        Toast.makeText(DirectorioActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void obtenerSesionUsuario() {
        JSONObject sesion = SessionManager.obtenerSesion(this);

        if (sesion == null) {
            mostrarEstado("No existe una sesión iniciada.");
            return;
        }

        accessToken = sesion.optString("access_token", "");

        if (accessToken.isEmpty()) {
            mostrarEstado("No se encontró el token de acceso.");
            return;
        }

        tvEstadoDirectorio.setText("Identificando usuario...");

        SupabaseProfileService.obtenerUsuarioActual(
                accessToken,
                new SupabaseProfileService.ResultadoCallback() {
                    @Override
                    public void onSuccess(String id) {
                        runOnUiThread(() -> {
                            userId = id;
                            cargarUsuarios("");
                        });
                    }

                    @Override
                    public void onError(String error) {
                        mostrarEstado(error);
                    }
                }
        );
    }

    private void configurarBusqueda() {
        etBuscarUsuarios.addTextChangedListener(
                new TextWatcher() {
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
                        busquedaPendiente = () -> {
                            if (userId != null) {
                                cargarUsuarios(termino);
                            }
                        };

                        handler.postDelayed(busquedaPendiente, 400);
                    }
                }
        );
    }

    private void cargarUsuarios(String termino) {
        if (userId == null || accessToken == null) {
            return;
        }

        final int solicitudActual = ++numeroSolicitud;
        tvEstadoDirectorio.setText("Buscando usuarios...");

        SupabaseProfileService.consultarUsuarios(
                accessToken,
                userId,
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

                            adapter.actualizarLista(usuarios);

                            if (usuarios.isEmpty()) {
                                tvEstadoDirectorio.setText("No se encontraron usuarios.");
                            } else {
                                tvEstadoDirectorio.setText("Usuarios encontrados: " + usuarios.size());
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
                            tvEstadoDirectorio.setText("Error: " + error);
                        });
                    }
                }
        );
    }

    private void seleccionarDestinatario(Usuario usuario) {
        new AlertDialog.Builder(this)
                .setTitle("Seleccionar destinatario")
                .setMessage(
                        "¿Deseas iniciar una conversación con " + usuario.getDisplayName() + "?"
                )
                .setNegativeButton("Cancelar", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("Iniciar chat", (dialog, which) -> {
                    String destinatarioId = usuario.getId();
                    String destinatarioNombre = usuario.getDisplayName();
                    String destinatarioFoto = usuario.getAvatarUrl() != null ? usuario.getAvatarUrl() : "";

                    if (accessToken == null || accessToken.isEmpty()) {
                        tvEstadoDirectorio.setText("Error: no hay token de sesión activo.");
                        return;
                    }

                    if (destinatarioId == null || destinatarioId.isEmpty()) {
                        tvEstadoDirectorio.setText("Error: el contacto no tiene un ID válido.");
                        return;
                    }

                    tvEstadoDirectorio.setText(
                            "Preparando conversación con " + destinatarioNombre + "..."
                    );

                    ConversationRepository repository = new ConversationRepository();
                    repository.getOrCreateDirectConversation(
                            accessToken,
                            destinatarioId,
                            new ConversationRepository.CreateConversationCallback() {
                                @Override
                                public void onSuccess(String conversationId) {
                                    abrirChat(conversationId, destinatarioNombre, destinatarioFoto);
                                }

                                @Override
                                public void onError(String errorMessage) {
                                    tvEstadoDirectorio.setText(
                                            "Error al crear conversación: " + errorMessage
                                    );
                                    Toast.makeText(
                                            DirectorioActivity.this,
                                            errorMessage,
                                            Toast.LENGTH_LONG
                                    ).show();
                                }
                            }
                    );
                })
                .show();
    }

    private void abrirChat(String conversationId, String tituloChat, String avatarUrl) {
        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra(ChatActivity.EXTRA_CONVERSATION_ID, conversationId);
        intent.putExtra(ChatActivity.EXTRA_OTHER_USER_NAME, tituloChat);
        intent.putExtra(ChatActivity.EXTRA_OTHER_USER_AVATAR, avatarUrl);
        startActivity(intent);
        finish();
    }

    private void mostrarEstado(String mensaje) {
        runOnUiThread(() -> tvEstadoDirectorio.setText(mensaje));
    }

    @Override
    protected void onDestroy() {
        if (busquedaPendiente != null) {
            handler.removeCallbacks(busquedaPendiente);
        }
        super.onDestroy();
    }
}
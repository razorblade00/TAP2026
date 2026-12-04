package com.example.fakesapp;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class GroupMembersActivity extends AppCompatActivity {

    public static final String EXTRA_CONVERSATION_ID = "conversation_id";
    public static final String EXTRA_GROUP_NAME = "group_name";

    private View barraSuperiorGrupo;
    private ImageButton btnVolverGrupo;
    private TextView tvTituloGrupoInfo;
    private TextView tvSubtituloIntegrantes;
    private RecyclerView rvIntegrantesGrupo;

    private UsuarioAdapter integrantesAdapter;
    private MessageRepository messageRepository;
    private ConversationRepository conversationRepository;

    private String accessToken = "";
    private String currentUserId = "";
    private String conversationId = "";
    private String groupName = "Grupo";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_group_members);

        barraSuperiorGrupo = findViewById(R.id.barraSuperiorGrupo);
        btnVolverGrupo = findViewById(R.id.btnVolverGrupo);
        tvTituloGrupoInfo = findViewById(R.id.tvTituloGrupoInfo);
        tvSubtituloIntegrantes = findViewById(R.id.tvSubtituloIntegrantes);
        rvIntegrantesGrupo = findViewById(R.id.rvIntegrantesGrupo);

        configurarInsets();

        conversationId = getIntent().getStringExtra(EXTRA_CONVERSATION_ID);
        if (conversationId == null) conversationId = "";

        groupName = getIntent().getStringExtra(EXTRA_GROUP_NAME);
        if (groupName == null || groupName.trim().isEmpty()) groupName = "Grupo";

        tvTituloGrupoInfo.setText(groupName);
        btnVolverGrupo.setOnClickListener(v -> finish());

        JSONObject sesion = SessionManager.obtenerSesion(this);
        if (sesion == null) {
            finish();
            return;
        }
        accessToken = sesion.optString("access_token", "");
        if (accessToken.isEmpty()) {
            finish();
            return;
        }

        messageRepository = new MessageRepository();
        conversationRepository = new ConversationRepository();

        rvIntegrantesGrupo.setLayoutManager(new LinearLayoutManager(this));
        integrantesAdapter = new UsuarioAdapter(this, this::alTocarIntegrante);
        rvIntegrantesGrupo.setAdapter(integrantesAdapter);

        cargarUsuarioYIntegrantes();
    }

    private void configurarInsets() {
        if (barraSuperiorGrupo == null) return;
        final int left = barraSuperiorGrupo.getPaddingLeft();
        final int top = barraSuperiorGrupo.getPaddingTop();
        final int right = barraSuperiorGrupo.getPaddingRight();
        final int bottom = barraSuperiorGrupo.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(barraSuperiorGrupo, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(left, top + bars.top, right, bottom);
            return insets;
        });
    }

    private void cargarUsuarioYIntegrantes() {
        SupabaseProfileService.obtenerUsuarioActual(
                accessToken,
                new SupabaseProfileService.ResultadoCallback() {
                    @Override
                    public void onSuccess(String id) {
                        runOnUiThread(() -> {
                            currentUserId = id;
                            obtenerIntegrantes();
                        });
                    }

                    @Override
                    public void onError(String error) {
                        runOnUiThread(() ->
                                tvSubtituloIntegrantes.setText("Error: " + error)
                        );
                    }
                }
        );
    }

    private void obtenerIntegrantes() {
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
                        integrantesAdapter.actualizarLista(membersList);
                        tvSubtituloIntegrantes.setText(membersList.size() + " integrantes");
                    }

                    @Override
                    public void onError(String errorMessage) {
                        tvSubtituloIntegrantes.setText("Error al cargar integrantes");
                        Toast.makeText(GroupMembersActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void alTocarIntegrante(Usuario usuario) {
        if (usuario == null || usuario.getId() == null || usuario.getId().isEmpty()) {
            return;
        }
        if (usuario.getId().equals(currentUserId)) {
            Toast.makeText(this, "Este eres tú", Toast.LENGTH_SHORT).show();
            return;
        }

        conversationRepository.getOrCreateDirectConversation(
                accessToken,
                usuario.getId(),
                new ConversationRepository.CreateConversationCallback() {
                    @Override
                    public void onSuccess(String directConversationId) {
                        Intent intent = new Intent(GroupMembersActivity.this, ChatActivity.class);
                        intent.putExtra(ChatActivity.EXTRA_CONVERSATION_ID, directConversationId);
                        intent.putExtra(ChatActivity.EXTRA_OTHER_USER_NAME, usuario.getDisplayName());
                        intent.putExtra(ChatActivity.EXTRA_OTHER_USER_AVATAR, usuario.getAvatarUrl());
                        startActivity(intent);
                        finish();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        Toast.makeText(GroupMembersActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }
}
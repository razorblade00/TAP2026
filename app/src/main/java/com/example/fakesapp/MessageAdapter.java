package com.example.fakesapp;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.MessageViewHolder> {

    private static final int VIEW_TYPE_SENT = 1;
    private static final int VIEW_TYPE_RECEIVED = 2;

    private static final int COLOR_CHECK_GRAY = Color.parseColor("#8696A0");
    private static final int COLOR_CHECK_BLUE = Color.parseColor("#34B7F1");
    private static final int COLOR_DELETED_TEXT = Color.parseColor("#8696A0");
    private static final int COLOR_HIGHLIGHT = Color.parseColor("#FFF59D");

    public interface OnMessageLongClickListener {
        void onMessageLongClick(MessageItem message);
    }

    private final String currentUserId;
    private final List<MessageItem> messages = new ArrayList<>();
    private final Map<String, String> memberNames = new HashMap<>();
    private final Map<String, String> memberAvatars = new HashMap<>();
    private final Set<String> urlsEnDescarga =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private OnMessageLongClickListener longClickListener;
    private boolean isGroupChat = false;
    private String searchQuery = "";

    private final ExecutorService imageExecutor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> imageCache;

    public MessageAdapter(String currentUserId) {
        this.currentUserId = currentUserId;
        int maxMemoryKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        int cacheSizeKb = Math.max(4096, maxMemoryKb / 8);
        this.imageCache = new LruCache<String, Bitmap>(cacheSizeKb) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap bitmap) {
                return bitmap.getByteCount() / 1024;
            }
        };
    }

    public void setIsGroupChat(boolean isGroupChat) {
        if (this.isGroupChat != isGroupChat) {
            this.isGroupChat = isGroupChat;
            notifyDataSetChanged();
        }
    }

    public void setGroupInfo(
            boolean isGroupChat,
            Map<String, String> names,
            Map<String, String> avatars
    ) {
        this.isGroupChat = isGroupChat;
        memberNames.clear();
        if (names != null) {
            memberNames.putAll(names);
        }
        memberAvatars.clear();
        if (avatars != null) {
            memberAvatars.putAll(avatars);
        }
        notifyDataSetChanged();
    }

    public void setOnMessageLongClickListener(OnMessageLongClickListener listener) {
        this.longClickListener = listener;
    }

    public List<Integer> setSearchQuery(String query) {
        this.searchQuery = query != null ? query.trim() : "";
        notifyDataSetChanged();
        return getMatchingPositions();
    }

    public List<Integer> getMatchingPositions() {
        List<Integer> positions = new ArrayList<>();
        if (searchQuery.isEmpty()) {
            return positions;
        }
        String lowerQuery = searchQuery.toLowerCase(Locale.getDefault());
        for (int i = 0; i < messages.size(); i++) {
            MessageItem item = messages.get(i);
            if (!item.isDeleted() && !item.isImage() && item.getContent() != null
                    && item.getContent().toLowerCase(Locale.getDefault()).contains(lowerQuery)) {
                positions.add(i);
            }
        }
        return positions;
    }

    @Override
    public int getItemViewType(int position) {
        MessageItem item = messages.get(position);
        return item.isSentByMe(currentUserId) ? VIEW_TYPE_SENT : VIEW_TYPE_RECEIVED;
    }

    @NonNull
    @Override
    public MessageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layoutId = (viewType == VIEW_TYPE_SENT)
                ? R.layout.item_message_sent
                : R.layout.item_message_received;

        View view = LayoutInflater.from(parent.getContext()).inflate(layoutId, parent, false);
        return new MessageViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull MessageViewHolder holder, int position) {
        MessageItem item = messages.get(position);
        boolean isMine = item.isSentByMe(currentUserId);

        if (holder.tvMensajeRemitente != null) {
            if (!isMine && isGroupChat) {
                String nombre = item.getSenderName();
                if ((nombre == null || nombre.trim().isEmpty()) && item.getSenderId() != null) {
                    nombre = memberNames.get(item.getSenderId());
                }
                if (nombre == null || nombre.trim().isEmpty()) {
                    nombre = "Participante";
                }
                holder.tvMensajeRemitente.setText(nombre);
                holder.tvMensajeRemitente.setVisibility(View.VISIBLE);
            } else {
                holder.tvMensajeRemitente.setVisibility(View.GONE);
            }
        }

        if (holder.ivAvatarRemitente != null) {
            if (!isMine && isGroupChat) {
                holder.ivAvatarRemitente.setVisibility(View.VISIBLE);
                String avatarUrl = item.getSenderId() != null
                        ? memberAvatars.get(item.getSenderId())
                        : "";
                if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                    cargarImagenBurbuja(holder.ivAvatarRemitente, avatarUrl, 96);
                } else {
                    holder.ivAvatarRemitente.setTag(null);
                    holder.ivAvatarRemitente.setImageResource(android.R.drawable.ic_menu_camera);
                }
            } else {
                holder.ivAvatarRemitente.setTag(null);
                holder.ivAvatarRemitente.setVisibility(View.GONE);
            }
        }

        holder.tvMensajeHora.setText(formatearHora(item.getCreatedAt()));

        if (item.isDeleted()) {
            if (holder.ivMensajeImagen != null) {
                holder.ivMensajeImagen.setVisibility(View.GONE);
                holder.ivMensajeImagen.setOnClickListener(null);
            }
            holder.tvMensajeTexto.setVisibility(View.VISIBLE);
            holder.tvMensajeTexto.setText(
                    isMine ? "🚫 Eliminaste este mensaje" : "🚫 Se eliminó este mensaje"
            );
            holder.tvMensajeTexto.setTypeface(null, Typeface.ITALIC);
            holder.tvMensajeTexto.setTextColor(COLOR_DELETED_TEXT);

            if (holder.tvMensajeEstado != null) {
                holder.tvMensajeEstado.setVisibility(View.GONE);
            }
            holder.itemView.setOnLongClickListener(null);
        } else if (item.isImage() && holder.ivMensajeImagen != null) {
            holder.tvMensajeTexto.setVisibility(View.GONE);
            holder.ivMensajeImagen.setVisibility(View.VISIBLE);
            cargarImagenBurbuja(holder.ivMensajeImagen, item.getContent(), 640);

            holder.ivMensajeImagen.setOnClickListener(v ->
                    mostrarImagenPantallaCompleta(v.getContext(), item.getContent())
            );

            if (holder.tvMensajeEstado != null) {
                if (isMine) {
                    aplicarEstadoPalomitas(
                            holder.tvMensajeEstado,
                            item.getDeliveredAt(),
                            item.getReadAt()
                    );
                    holder.tvMensajeEstado.setVisibility(View.VISIBLE);
                } else {
                    holder.tvMensajeEstado.setVisibility(View.GONE);
                }
            }

            if (isMine && longClickListener != null) {
                View.OnLongClickListener longListener = v -> {
                    longClickListener.onMessageLongClick(item);
                    return true;
                };
                holder.itemView.setOnLongClickListener(longListener);
                holder.ivMensajeImagen.setOnLongClickListener(longListener);
            } else {
                holder.itemView.setOnLongClickListener(null);
                holder.ivMensajeImagen.setOnLongClickListener(null);
            }
        } else {
            if (holder.ivMensajeImagen != null) {
                holder.ivMensajeImagen.setVisibility(View.GONE);
                holder.ivMensajeImagen.setOnClickListener(null);
            }
            holder.tvMensajeTexto.setVisibility(View.VISIBLE);
            aplicarTextoConResaltado(holder.tvMensajeTexto, item.getContent());
            holder.tvMensajeTexto.setTypeface(null, Typeface.NORMAL);
            holder.tvMensajeTexto.setTextColor(holder.defaultTextColor);

            if (holder.tvMensajeEstado != null) {
                if (isMine) {
                    aplicarEstadoPalomitas(
                            holder.tvMensajeEstado,
                            item.getDeliveredAt(),
                            item.getReadAt()
                    );
                    holder.tvMensajeEstado.setVisibility(View.VISIBLE);
                } else {
                    holder.tvMensajeEstado.setVisibility(View.GONE);
                }
            }

            if (isMine && longClickListener != null) {
                holder.itemView.setOnLongClickListener(v -> {
                    longClickListener.onMessageLongClick(item);
                    return true;
                });
            } else {
                holder.itemView.setOnLongClickListener(null);
            }
        }
    }

    private void cargarImagenBurbuja(ImageView imageView, String urlString, int targetSizePx) {
        if (urlString == null || urlString.trim().isEmpty()) {
            imageView.setImageResource(android.R.drawable.ic_menu_gallery);
            return;
        }
        String cacheKey = urlString + "_" + targetSizePx;
        imageView.setTag(cacheKey);

        Bitmap cached = imageCache.get(cacheKey);
        if (cached != null) {
            imageView.setImageBitmap(cached);
            return;
        }

        imageView.setImageResource(
                targetSizePx <= 120
                        ? android.R.drawable.ic_menu_camera
                        : android.R.drawable.ic_menu_gallery
        );

        // Si esta URL ya se está descargando, no lanzamos otro hilo;
        // cuando termine la descarga en curso, notifyDataSetChanged() pintará todas las burbujas.
        if (!urlsEnDescarga.add(cacheKey)) {
            return;
        }

        imageExecutor.execute(() -> {
            try {
                Bitmap bmp = descargarBitmapEscalado(urlString, targetSizePx, targetSizePx);
                if (bmp != null) {
                    imageCache.put(cacheKey, bmp);
                    mainHandler.post(() -> {
                        if (cacheKey.equals(imageView.getTag())) {
                            imageView.setImageBitmap(bmp);
                        }
                        notifyDataSetChanged();
                    });
                }
            } finally {
                urlsEnDescarga.remove(cacheKey);
            }
        });
    }

    private Bitmap descargarBitmapEscalado(String urlString, int reqWidth, int reqHeight) {
        byte[] data = descargarBytesUrl(urlString);
        if (data == null || data.length == 0) {
            return null;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);

        int inSampleSize = 1;
        if (options.outHeight > reqHeight || options.outWidth > reqWidth) {
            int halfHeight = options.outHeight / 2;
            int halfWidth = options.outWidth / 2;
            while ((halfHeight / inSampleSize) >= reqHeight
                    && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }

        options.inJustDecodeBounds = false;
        options.inSampleSize = inSampleSize;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private byte[] descargarBytesUrl(String urlString) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    baos.write(buffer, 0, read);
                }
                return baos.toByteArray();
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private void mostrarImagenPantallaCompleta(Context context, String urlString) {
        if (urlString == null || urlString.isEmpty()) return;
        Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        ImageView fullView = new ImageView(context);
        fullView.setBackgroundColor(Color.BLACK);
        fullView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        fullView.setOnClickListener(v -> dialog.dismiss());

        Bitmap cached = imageCache.get(urlString + "_1280");
        if (cached != null) {
            fullView.setImageBitmap(cached);
        } else {
            cargarImagenBurbuja(fullView, urlString, 1280);
        }

        dialog.setContentView(fullView);
        dialog.show();
    }

    private void aplicarTextoConResaltado(TextView textView, String content) {
        if (content == null) {
            textView.setText("");
            return;
        }
        if (searchQuery.isEmpty()) {
            textView.setText(content);
            return;
        }

        String lowerContent = content.toLowerCase(Locale.getDefault());
        String lowerQuery = searchQuery.toLowerCase(Locale.getDefault());
        SpannableString spannable = new SpannableString(content);

        int index = lowerContent.indexOf(lowerQuery);
        while (index >= 0) {
            spannable.setSpan(
                    new BackgroundColorSpan(COLOR_HIGHLIGHT),
                    index,
                    index + lowerQuery.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
            index = lowerContent.indexOf(lowerQuery, index + lowerQuery.length());
        }
        textView.setText(spannable);
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    public void actualizarMensajes(List<MessageItem> nuevosMensajes) {
        messages.clear();

        if (nuevosMensajes != null) {
            for (MessageItem item : nuevosMensajes) {
                if (item != null && !contieneMensaje(item.getId())) {
                    messages.add(item);
                }
            }
        }

        notifyDataSetChanged();
    }

    public boolean agregarMensaje(MessageItem nuevoMensaje) {
        if (nuevoMensaje == null) {
            return false;
        }

        if (contieneMensaje(nuevoMensaje.getId())) {
            return false;
        }

        messages.add(nuevoMensaje);
        notifyItemInserted(messages.size() - 1);
        return true;
    }

    public void actualizarEstadoMensaje(String messageId, String newStatus) {
        if (messageId == null || messageId.trim().isEmpty()) {
            return;
        }

        for (int i = 0; i < messages.size(); i++) {
            MessageItem item = messages.get(i);

            if (messageId.equals(item.getId())) {
                item.setStatus(newStatus);
                notifyItemChanged(i);
                return;
            }
        }
    }

    public void marcarMensajeComoEliminado(String messageId) {
        if (messageId == null || messageId.trim().isEmpty()) {
            return;
        }

        for (int i = 0; i < messages.size(); i++) {
            MessageItem item = messages.get(i);

            if (messageId.equals(item.getId())) {
                item.markAsDeleted();
                notifyItemChanged(i);
                return;
            }
        }
    }

    public boolean contieneMensaje(String messageId) {
        if (messageId == null || messageId.trim().isEmpty()) {
            return false;
        }

        for (MessageItem existing : messages) {
            if (messageId.equals(existing.getId())) {
                return true;
            }
        }

        return false;
    }

    public void liberarRecursos() {
        mainHandler.removeCallbacksAndMessages(null);
        imageExecutor.shutdownNow();
        imageCache.evictAll();
        urlsEnDescarga.clear();
    }

    private void aplicarEstadoPalomitas(
            TextView tvEstado,
            String deliveredAt,
            String readAt
    ) {
        if (readAt != null && !readAt.isEmpty()) {
            tvEstado.setText("✓✓");
            tvEstado.setTextColor(COLOR_CHECK_BLUE);
        } else if (deliveredAt != null && !deliveredAt.isEmpty()) {
            tvEstado.setText("✓✓");
            tvEstado.setTextColor(COLOR_CHECK_GRAY);
        } else {
            tvEstado.setText("✓");
            tvEstado.setTextColor(COLOR_CHECK_GRAY);
        }
    }

    private String formatearHora(String isoDate) {
        if (isoDate == null || isoDate.trim().isEmpty()) {
            return "";
        }

        String[] patrones = {
                "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
        };

        for (String patron : patrones) {
            try {
                SimpleDateFormat parser = new SimpleDateFormat(patron, Locale.US);

                if (patron.endsWith("'Z'")) {
                    parser.setTimeZone(TimeZone.getTimeZone("UTC"));
                }

                Date fecha = parser.parse(isoDate.trim());

                if (fecha != null) {
                    SimpleDateFormat salida = new SimpleDateFormat(
                            "HH:mm",
                            Locale.getDefault()
                    );
                    return salida.format(fecha);
                }

            } catch (Exception ignored) {
            }
        }

        int idxT = isoDate.indexOf('T');
        if (idxT != -1 && isoDate.length() >= idxT + 6) {
            return isoDate.substring(idxT + 1, idxT + 6);
        }

        return "";
    }

    static class MessageViewHolder extends RecyclerView.ViewHolder {

        @Nullable
        final ImageView ivAvatarRemitente;
        @Nullable
        final TextView tvMensajeRemitente;
        @Nullable
        final ImageView ivMensajeImagen;
        final TextView tvMensajeTexto;
        final TextView tvMensajeHora;
        final int defaultTextColor;

        @Nullable
        final TextView tvMensajeEstado;

        MessageViewHolder(@NonNull View itemView) {
            super(itemView);

            ivAvatarRemitente = itemView.findViewById(R.id.ivAvatarRemitente);
            tvMensajeRemitente = itemView.findViewById(R.id.tvMensajeRemitente);
            ivMensajeImagen = itemView.findViewById(R.id.ivMensajeImagen);
            tvMensajeTexto = itemView.findViewById(R.id.tvMensajeTexto);
            tvMensajeHora = itemView.findViewById(R.id.tvMensajeHora);
            tvMensajeEstado = itemView.findViewById(R.id.tvMensajeEstado);
            defaultTextColor = tvMensajeTexto.getCurrentTextColor();
        }
    }
}
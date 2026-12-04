package com.example.fakesapp;

import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class SearchMessageAdapter extends RecyclerView.Adapter<SearchMessageAdapter.ViewHolder> {

    public interface OnResultClickListener {
        void onResultClick(SearchMessageResult result);
    }

    private static final int COLOR_HIGHLIGHT = Color.parseColor("#FFF59D");

    private final List<SearchMessageResult> resultados = new ArrayList<>();
    private final String currentUserId;
    private final OnResultClickListener listener;
    private String queryActual = "";

    public SearchMessageAdapter(String currentUserId, OnResultClickListener listener) {
        this.currentUserId = currentUserId;
        this.listener = listener;
    }

    public void actualizarResultados(List<SearchMessageResult> nuevos, String query) {
        resultados.clear();
        if (nuevos != null) {
            resultados.addAll(nuevos);
        }
        this.queryActual = query != null ? query.trim() : "";
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_search_message, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SearchMessageResult item = resultados.get(position);

        holder.tvChatTitle.setText(item.getChatTitle());
        holder.tvTime.setText(formatearFechaCorta(item.getCreatedAt()));

        String prefijo = "";
        if (currentUserId != null && currentUserId.equals(item.getSenderId())) {
            prefijo = "Tú: ";
        } else if ("group".equalsIgnoreCase(item.getConversationType())
                && item.getSenderName() != null && !item.getSenderName().isEmpty()) {
            prefijo = item.getSenderName() + ": ";
        }

        String textoCompleto = prefijo + (item.getContent() != null ? item.getContent() : "");
        aplicarResaltado(holder.tvSnippet, textoCompleto, prefijo.length());

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onResultClick(item);
            }
        });
    }

    private void aplicarResaltado(TextView tv, String fullText, int startOffset) {
        if (queryActual.isEmpty() || fullText.length() <= startOffset) {
            tv.setText(fullText);
            return;
        }
        String lowerFull = fullText.toLowerCase(Locale.getDefault());
        String lowerQuery = queryActual.toLowerCase(Locale.getDefault());
        SpannableString spannable = new SpannableString(fullText);

        int idx = lowerFull.indexOf(lowerQuery, startOffset);
        while (idx >= 0) {
            spannable.setSpan(
                    new BackgroundColorSpan(COLOR_HIGHLIGHT),
                    idx,
                    idx + lowerQuery.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
            idx = lowerFull.indexOf(lowerQuery, idx + lowerQuery.length());
        }
        tv.setText(spannable);
    }

    private String formatearFechaCorta(String isoDate) {
        if (isoDate == null || isoDate.length() < 16) {
            return "";
        }
        try {
            String trimmed = isoDate.substring(0, 19);
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            parser.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date date = parser.parse(trimmed);
            if (date != null) {
                return new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(date);
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    @Override
    public int getItemCount() {
        return resultados.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvChatTitle;
        final TextView tvTime;
        final TextView tvSnippet;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvChatTitle = itemView.findViewById(R.id.tvSearchChatTitle);
            tvTime = itemView.findViewById(R.id.tvSearchMessageTime);
            tvSnippet = itemView.findViewById(R.id.tvSearchMessageSnippet);
        }
    }
}
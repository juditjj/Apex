package com.example.apex;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.media.MediaPlayer;
import android.graphics.Color;
import android.widget.Toast;
import java.io.IOException;
import androidx.annotation.NonNull;
import android.media.MediaPlayer;
import android.content.Intent;
import android.content.Context;
import android.text.SpannableString;
import android.graphics.Color;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.TextPaint;
import android.widget.LinearLayout;
import android.view.LayoutInflater;
import android.widget.Toast;
import java.io.IOException;

import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;

public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.ViewHolder> {

    private List<BulletinMessage> messageList = new ArrayList<>();

    public void setMessages(List<BulletinMessage> messages) {
        this.messageList = messages;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_chat_terminal, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        BulletinMessage msg = messageList.get(position);

        // Always reset container
        holder.messageContainer.removeAllViews();
        holder.tvTerminalText.setOnClickListener(null);

        String content = msg.getMessageContent();

        if (content.startsWith("AUDIO:")) {

            // Format: AUDIO:ME:/path OR AUDIO:THEM:/path
            String[] parts = content.split(":", 3);
            if (parts.length < 3) return;

            String filePath = parts[2];

            holder.tvTerminalText.setVisibility(View.VISIBLE);
            holder.tvTerminalText.setText("▶ 🎤 Voice Message (Tap to Play)");
            holder.tvTerminalText.setTextColor(Color.parseColor("#B28DFF"));

            holder.tvTerminalText.setOnClickListener(v -> {
                try {
                    MediaPlayer player = new MediaPlayer();
                    player.setDataSource(filePath);
                    player.prepare();
                    player.start();
                } catch (IOException e) {
                    Toast.makeText(
                            holder.itemView.getContext(),
                            "Unable to play audio",
                            Toast.LENGTH_SHORT
                    ).show();
                }
            });

            holder.messageContainer.addView(holder.tvTerminalText);
            return;
        }

        // ================= TEXT MESSAGE (TERMINAL STYLE) =================
        holder.tvTerminalText.setVisibility(View.VISIBLE);

        SpannableString spannable = new SpannableString(content);

        // Highlight @username (cyan, not clickable)
        int atIndex = content.indexOf("@");
        if (atIndex != -1) {
            int end = content.indexOf(" ", atIndex);
            if (end == -1) end = content.length();

            spannable.setSpan(
                    new ForegroundColorSpan(Color.CYAN),
                    atIndex,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }

        // Detect 6-digit room code (clickable)
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("\\b\\d{6}\\b").matcher(content);

        if (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            String roomCode = content.substring(start, end);

            ClickableSpan clickableSpan = new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    Context ctx = widget.getContext();
                    Intent intent = new Intent(ctx, PrivateChatActivity.class);
                    intent.putExtra("JOIN_KEY", roomCode);
                    ctx.startActivity(intent);
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    ds.setColor(Color.CYAN);
                    ds.setUnderlineText(false);
                }
            };

            spannable.setSpan(
                    clickableSpan,
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }

        holder.tvTerminalText.setText(spannable);
        holder.tvTerminalText.setMovementMethod(LinkMovementMethod.getInstance());
        holder.tvTerminalText.setHighlightColor(Color.TRANSPARENT);

        holder.messageContainer.addView(holder.tvTerminalText);
    }






    @Override
    public int getItemCount() {
        return messageList.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvTerminalText;
        LinearLayout messageContainer;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvTerminalText = itemView.findViewById(R.id.tvTerminalText);
            messageContainer = itemView.findViewById(R.id.messageContainer);
        }
    }

}
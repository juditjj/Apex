package com.example.apex;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.RecyclerView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import android.media.MediaPlayer;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

public class BulletinAdapter extends RecyclerView.Adapter<BulletinAdapter.ViewHolder> {

    private static final long MESSAGE_LIFESPAN = 3600000; // 1 Hour.

    private List<BulletinMessage> messageList = new ArrayList<>();
    private String currentUsername;
    private MediaPlayer mediaPlayer;

    public void setCurrentUsername(String username) {
        this.currentUsername = username;
        notifyDataSetChanged();
    }

    public void setMessages(List<BulletinMessage> messages) {
        this.messageList = messages;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_bulletin_message, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        BulletinMessage msg = messageList.get(position);

        long minutesLeft = (MESSAGE_LIFESPAN - (System.currentTimeMillis() - msg.getTimestamp())) / 60000;

        if (minutesLeft > 0) {
            holder.itemView.setVisibility(View.VISIBLE);
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) holder.itemView.getLayoutParams();
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            params.topMargin = (int) (4 * holder.itemView.getContext().getResources().getDisplayMetrics().density);
            params.bottomMargin = (int) (4 * holder.itemView.getContext().getResources().getDisplayMetrics().density);
            params.leftMargin = (int) (8 * holder.itemView.getContext().getResources().getDisplayMetrics().density);
            params.rightMargin = (int) (8 * holder.itemView.getContext().getResources().getDisplayMetrics().density);
            holder.itemView.setLayoutParams(params);

            holder.tvTimer.setText(minutesLeft + "m left");
            holder.tvTimer.setVisibility(View.VISIBLE);
        } else {
            holder.itemView.setVisibility(View.GONE);
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) holder.itemView.getLayoutParams();
            params.height = 0;
            params.topMargin = 0;
            params.bottomMargin = 0;
            holder.itemView.setLayoutParams(params);
            return;
        }

        // 1. Set Basic Content
        holder.tvUsername.setText(msg.getUsername());
        holder.tvContent.setText(msg.getMessageContent());

        // 2. Format Timestamp
        SimpleDateFormat sdf = new SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault());
        holder.tvTime.setText(sdf.format(new Date(msg.getTimestamp())));

        // 3. Set Purple Theme Styling
        holder.cardView.setCardBackgroundColor(android.graphics.Color.parseColor("#9C77D6"));
        holder.tvUsername.setTextColor(android.graphics.Color.WHITE);
        holder.tvContent.setTextColor(android.graphics.Color.parseColor("#E0E0E0"));
        holder.tvTime.setTextColor(android.graphics.Color.parseColor("#B3FFFFFF"));

        // 6. Ensure Voice/SOS layouts are hidden (Cleanup)
        if (holder.layoutVoice != null) holder.layoutVoice.setVisibility(View.GONE);
        holder.tvContent.setVisibility(View.VISIBLE);
    }

    @Override
    public int getItemCount() {
        return messageList.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvUsername, tvContent, tvTime;
        TextView tvTimer; // Replaces ivDelete
        CardView cardView;
        LinearLayout layoutVoice;
        ImageButton btnPlayVoice;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            // The itemView itself is the CardView in your new design
            cardView = (CardView) itemView;
            tvUsername = itemView.findViewById(R.id.tvMsgUsername);
            tvContent = itemView.findViewById(R.id.tvMsgContent);
            tvTime = itemView.findViewById(R.id.tvMsgTime);
            layoutVoice = itemView.findViewById(R.id.layoutVoice);
            btnPlayVoice = itemView.findViewById(R.id.btnPlayVoice);

            ImageView oldIvDelete = itemView.findViewById(R.id.ivDelete);
            ViewGroup parent = (ViewGroup) oldIvDelete.getParent();
            int index = parent.indexOfChild(oldIvDelete);
            parent.removeView(oldIvDelete);

            tvTimer = new TextView(itemView.getContext());
            tvTimer.setId(R.id.ivDelete); // Preserve ID just in case
            tvTimer.setTextColor(android.graphics.Color.parseColor("#B3FFFFFF")); // Distinct color for timer
            tvTimer.setTypeface(null, android.graphics.Typeface.BOLD);
            android.view.ViewGroup.LayoutParams lp = oldIvDelete.getLayoutParams();
            lp.width = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
            tvTimer.setLayoutParams(lp);
            parent.addView(tvTimer, index);
        }
    }
}
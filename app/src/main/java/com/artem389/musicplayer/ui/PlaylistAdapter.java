package com.artem389.musicplayer.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.PlaylistWithCount;
import com.artem389.musicplayer.databinding.ItemPlaylistBinding;

import java.util.Objects;

public class PlaylistAdapter extends ListAdapter<PlaylistWithCount, PlaylistAdapter.ViewHolder> {
    public interface Listener {
        void onPlaylistClick(PlaylistWithCount item);

        void onPlaylistMore(PlaylistWithCount item);
    }

    private final Listener listener;

    public PlaylistAdapter(Listener listener) {
        super(DIFF);
        this.listener = listener;
        setHasStableIds(true);
    }

    private static final DiffUtil.ItemCallback<PlaylistWithCount> DIFF =
            new DiffUtil.ItemCallback<PlaylistWithCount>() {
                @Override
                public boolean areItemsTheSame(
                        @NonNull PlaylistWithCount oldItem,
                        @NonNull PlaylistWithCount newItem
                ) {
                    return oldItem.playlist.id == newItem.playlist.id;
                }

                @Override
                public boolean areContentsTheSame(
                        @NonNull PlaylistWithCount oldItem,
                        @NonNull PlaylistWithCount newItem
                ) {
                    return oldItem.playlist.id == newItem.playlist.id
                            && oldItem.trackCount == newItem.trackCount
                            && Objects.equals(oldItem.playlist.name, newItem.playlist.name);
                }
            };

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPlaylistBinding binding = ItemPlaylistBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        PlaylistWithCount item = getItem(position);
        holder.binding.name.setText(item.playlist.name);
        holder.binding.count.setText(
                holder.itemView.getResources().getQuantityString(
                        R.plurals.playlist_tracks,
                        item.trackCount,
                        item.trackCount
                )
        );
        holder.binding.getRoot().setOnClickListener(view -> listener.onPlaylistClick(item));
        holder.binding.more.setOnClickListener(view -> listener.onPlaylistMore(item));
    }

    @Override
    public long getItemId(int position) {
        return getItem(position).playlist.id;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemPlaylistBinding binding;

        ViewHolder(ItemPlaylistBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

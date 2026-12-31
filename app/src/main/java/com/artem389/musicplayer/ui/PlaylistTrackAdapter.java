package com.artem389.musicplayer.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.CoverLoader;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.ItemTrackBinding;
import com.artem389.musicplayer.playback.PlaybackHelper;

import java.util.ArrayList;
import java.util.List;

public class PlaylistTrackAdapter
        extends RecyclerView.Adapter<PlaylistTrackAdapter.ViewHolder> {
    public interface Listener {
        void onTrackClick(int position);

        void onFavoriteClick(Track track);

        void onMoreClick(Track track);
    }

    private final Listener listener;
    private final CoverLoader coverLoader;
    private final List<Track> items = new ArrayList<>();

    public PlaylistTrackAdapter(Listener listener, CoverLoader coverLoader) {
        this.listener = listener;
        this.coverLoader = coverLoader;
        setHasStableIds(true);
    }

    public void setItems(List<Track> tracks) {
        items.clear();
        if (tracks != null) {
            items.addAll(tracks);
        }
        notifyDataSetChanged();
    }

    public List<Track> getItems() {
        return new ArrayList<>(items);
    }

    public void moveItem(int from, int to) {
        if (from < 0 || to < 0 || from >= items.size() || to >= items.size() || from == to) {
            return;
        }
        Track track = items.remove(from);
        items.add(to, track);
        notifyItemMoved(from, to);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemTrackBinding binding = ItemTrackBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Track track = items.get(position);
        holder.binding.title.setText(track.title);
        holder.binding.artist.setText(track.artist);
        holder.binding.duration.setText(PlaybackHelper.formatDuration(track.duration));
        holder.binding.duration.setVisibility(
                track.duration > 0 ? android.view.View.VISIBLE : android.view.View.GONE
        );
        holder.binding.favorite.setImageResource(
                track.favorite ? R.drawable.ic_favorite : R.drawable.ic_favorite_border
        );
        holder.binding.favorite.setContentDescription(
                holder.itemView.getContext().getString(
                        track.favorite ? R.string.unfavorite : R.string.favorite
                )
        );
        coverLoader.load(track.contentUri, holder.binding.cover);

        holder.binding.getRoot().setOnClickListener(view -> {
            int adapterPosition = holder.getBindingAdapterPosition();
            if (adapterPosition != RecyclerView.NO_POSITION) {
                listener.onTrackClick(adapterPosition);
            }
        });
        holder.binding.favorite.setOnClickListener(view -> listener.onFavoriteClick(track));
        holder.binding.more.setOnClickListener(view -> listener.onMoreClick(track));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemTrackBinding binding;

        ViewHolder(ItemTrackBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

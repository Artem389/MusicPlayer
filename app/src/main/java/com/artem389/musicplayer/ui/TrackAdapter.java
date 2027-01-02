package com.artem389.musicplayer.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.CoverLoader;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.ItemTrackBinding;
import com.artem389.musicplayer.playback.PlaybackHelper;

import java.util.Objects;

public class TrackAdapter extends ListAdapter<Track, TrackAdapter.ViewHolder> {
    public interface Listener {
        void onTrackClick(int position);

        void onFavoriteClick(Track track);

        void onMoreClick(Track track);
    }

    private final Listener listener;
    private final CoverLoader coverLoader;

    public TrackAdapter(Listener listener, CoverLoader coverLoader) {
        super(DIFF);
        this.listener = listener;
        this.coverLoader = coverLoader;
        setHasStableIds(true);
    }

    private static final DiffUtil.ItemCallback<Track> DIFF = new DiffUtil.ItemCallback<Track>() {
        @Override
        public boolean areItemsTheSame(@NonNull Track oldItem, @NonNull Track newItem) {
            return oldItem.id == newItem.id;
        }

        @Override
        public boolean areContentsTheSame(@NonNull Track oldItem, @NonNull Track newItem) {
            return oldItem.id == newItem.id
                    && oldItem.favorite == newItem.favorite
                    && oldItem.category == newItem.category
                    && oldItem.waveExcluded == newItem.waveExcluded
                    && oldItem.duration == newItem.duration
                    && Objects.equals(oldItem.title, newItem.title)
                    && Objects.equals(oldItem.artist, newItem.artist)
                    && Objects.equals(oldItem.displayName, newItem.displayName)
                    && Objects.equals(oldItem.contentUri, newItem.contentUri);
        }
    };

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
        Track track = getItem(position);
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
    public long getItemId(int position) {
        return getItem(position).id;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemTrackBinding binding;

        ViewHolder(ItemTrackBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

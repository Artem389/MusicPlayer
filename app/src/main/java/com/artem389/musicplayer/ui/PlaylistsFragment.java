package com.artem389.musicplayer.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.artem389.musicplayer.MainActivity;
import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.CoverLoader;
import com.artem389.musicplayer.data.PlaylistWithCount;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.FragmentPlaylistsBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

public class PlaylistsFragment extends Fragment
        implements PlaylistAdapter.Listener, TrackAdapter.Listener {

    private FragmentPlaylistsBinding binding;
    private PlaylistsViewModel viewModel;
    private PlaylistAdapter playlistAdapter;
    private TrackAdapter trackAdapter;
    private OnBackPressedCallback backCallback;
    private long selectedPlaylistId;
    private String selectedPlaylistName;
    private int playlistCount;
    private int trackCount;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentPlaylistsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(PlaylistsViewModel.class);
        viewModel.clearSelection();

        binding.toolbar.inflateMenu(R.menu.playlists_menu);
        binding.toolbar.getMenu().findItem(R.id.action_add_playlist)
                .setOnMenuItemClickListener(item -> {
                    showCreateDialog();
                    return true;
                });

        playlistAdapter = new PlaylistAdapter(this);
        binding.playlistsList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.playlistsList.setAdapter(playlistAdapter);

        trackAdapter = new TrackAdapter(this, CoverLoader.get(requireContext()));
        binding.playlistTracksList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.playlistTracksList.setAdapter(trackAdapter);

        viewModel.getPlaylists().observe(getViewLifecycleOwner(), playlists -> {
            playlistCount = playlists == null ? 0 : playlists.size();
            playlistAdapter.submitList(playlists);
            updateListEmpty();
        });
        viewModel.getSelectedTracks().observe(getViewLifecycleOwner(), tracks -> {
            trackCount = tracks == null ? 0 : tracks.size();
            trackAdapter.submitList(tracks);
            updateDetailEmpty();
        });

        backCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                showList();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(
                getViewLifecycleOwner(),
                backCallback
        );
        showList();
    }

    private void showCreateDialog() {
        EditText input = new EditText(requireContext());
        input.setHint(R.string.playlist_name);
        input.setSingleLine(true);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.new_playlist)
                .setView(input)
                .setPositiveButton(R.string.create, (dialog, which) -> {
                    String name = input.getText() == null ? "" : input.getText().toString();
                    viewModel.createPlaylist(name);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showDetail(PlaylistWithCount item) {
        selectedPlaylistId = item.playlist.id;
        selectedPlaylistName = item.playlist.name;
        viewModel.selectPlaylist(selectedPlaylistId);

        binding.listContainer.setVisibility(View.GONE);
        binding.detailContainer.setVisibility(View.VISIBLE);
        binding.toolbar.setTitle(selectedPlaylistName);
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        binding.toolbar.setNavigationOnClickListener(v -> showList());
        if (backCallback != null) {
            backCallback.setEnabled(true);
        }
        if (binding.toolbar.getMenu().findItem(R.id.action_add_playlist) != null) {
            binding.toolbar.getMenu().findItem(R.id.action_add_playlist).setVisible(false);
        }
        updateDetailEmpty();
    }

    private void showList() {
        viewModel.clearSelection();
        binding.listContainer.setVisibility(View.VISIBLE);
        binding.detailContainer.setVisibility(View.GONE);
        binding.toolbar.setTitle(R.string.nav_playlists);
        binding.toolbar.setNavigationIcon(null);
        binding.toolbar.setNavigationOnClickListener(null);
        if (backCallback != null) {
            backCallback.setEnabled(false);
        }
        if (binding.toolbar.getMenu().findItem(R.id.action_add_playlist) != null) {
            binding.toolbar.getMenu().findItem(R.id.action_add_playlist).setVisible(true);
        }
        updateListEmpty();
    }

    private void updateListEmpty() {
        if (binding == null) {
            return;
        }
        boolean empty = playlistCount == 0;
        binding.playlistsList.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    private void updateDetailEmpty() {
        if (binding == null) {
            return;
        }
        boolean empty = trackCount == 0;
        binding.playlistTracksList.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.detailEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onPlaylistClick(PlaylistWithCount item) {
        showDetail(item);
    }

    @Override
    public void onPlaylistMore(PlaylistWithCount item) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(item.playlist.name)
                .setItems(new CharSequence[]{getString(R.string.delete_playlist)}, (dialog, which) ->
                        confirmDeletePlaylist(item)
                )
                .show();
    }

    private void confirmDeletePlaylist(PlaylistWithCount item) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.delete_playlist)
                .setMessage(getString(R.string.delete_playlist_confirm, item.playlist.name))
                .setPositiveButton(R.string.delete, (dialog, which) ->
                        viewModel.deletePlaylist(item.playlist.id)
                )
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onTrackClick(int position) {
        List<Track> tracks = trackAdapter.getCurrentList();
        if (!tracks.isEmpty() && position >= 0 && position < tracks.size()
                && requireActivity() instanceof MainActivity) {
            ((MainActivity) requireActivity()).playTracks(tracks, position);
        }
    }

    @Override
    public void onFavoriteClick(Track track) {
        viewModel.toggleFavorite(track);
    }

    @Override
    public void onMoreClick(Track track) {
        if (selectedPlaylistId == 0) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(track.title)
                .setItems(new CharSequence[]{getString(R.string.remove_from_playlist)}, (dialog, which) ->
                        viewModel.removeTrack(selectedPlaylistId, track.id)
                )
                .show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

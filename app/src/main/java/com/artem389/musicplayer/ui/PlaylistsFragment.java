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
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.artem389.musicplayer.MainActivity;
import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.CoverLoader;
import com.artem389.musicplayer.data.PlaylistWithCount;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.FragmentPlaylistsBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

public class PlaylistsFragment extends Fragment
        implements PlaylistAdapter.Listener, PlaylistTrackAdapter.Listener {

    private FragmentPlaylistsBinding binding;
    private PlaylistsViewModel viewModel;
    private PlaylistAdapter playlistAdapter;
    private PlaylistTrackAdapter trackAdapter;
    private OnBackPressedCallback backCallback;
    private long selectedPlaylistId;
    private String selectedPlaylistName;
    private int playlistCount;
    private int trackCount;
    private List<Long> persistedOrder = new ArrayList<>();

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
        binding.toolbar.getMenu().findItem(R.id.action_rename_playlist)
                .setOnMenuItemClickListener(item -> {
                    if (selectedPlaylistId != 0) {
                        showRenameDialog(selectedPlaylistId, selectedPlaylistName);
                    }
                    return true;
                });
        binding.toolbar.getMenu().findItem(R.id.action_delete_playlist)
                .setOnMenuItemClickListener(item -> {
                    if (selectedPlaylistId != 0) {
                        confirmDeletePlaylist(selectedPlaylistId, selectedPlaylistName);
                    }
                    return true;
                });

        playlistAdapter = new PlaylistAdapter(this);
        binding.playlistsList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.playlistsList.setAdapter(playlistAdapter);

        trackAdapter = new PlaylistTrackAdapter(this, CoverLoader.get(requireContext()));
        binding.playlistTracksList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.playlistTracksList.setAdapter(trackAdapter);

        ItemTouchHelper touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN,
                0
        ) {
            @Override
            public boolean onMove(
                    @NonNull RecyclerView recyclerView,
                    @NonNull RecyclerView.ViewHolder viewHolder,
                    @NonNull RecyclerView.ViewHolder target
            ) {
                if (selectedPlaylistId == 0) {
                    return false;
                }
                trackAdapter.moveItem(
                        viewHolder.getBindingAdapterPosition(),
                        target.getBindingAdapterPosition()
                );
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return selectedPlaylistId != 0;
            }

            @Override
            public void clearView(
                    @NonNull RecyclerView recyclerView,
                    @NonNull RecyclerView.ViewHolder viewHolder
            ) {
                super.clearView(recyclerView, viewHolder);
                if (selectedPlaylistId == 0) {
                    return;
                }
                List<Long> ids = idsOf(trackAdapter.getItems());
                if (!ids.equals(persistedOrder)) {
                    persistedOrder = ids;
                    viewModel.reorderPlaylist(selectedPlaylistId, ids);
                }
            }
        });
        touchHelper.attachToRecyclerView(binding.playlistTracksList);

        viewModel.getPlaylists().observe(getViewLifecycleOwner(), playlists -> {
            playlistCount = playlists == null ? 0 : playlists.size();
            playlistAdapter.submitList(playlists);
            updateListEmpty();
        });
        viewModel.getSelectedTracks().observe(getViewLifecycleOwner(), tracks -> {
            trackCount = tracks == null ? 0 : tracks.size();
            trackAdapter.setItems(tracks);
            persistedOrder = idsOf(tracks);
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

    private void showRenameDialog(long playlistId, String currentName) {
        EditText input = new EditText(requireContext());
        String name = currentName == null ? "" : currentName;
        input.setSingleLine(true);
        input.setText(name);
        input.setSelection(input.getText().length());
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.rename_playlist)
                .setView(input)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    String value = input.getText() == null
                            ? ""
                            : input.getText().toString().trim();
                    if (value.isEmpty()) {
                        return;
                    }
                    viewModel.renamePlaylist(playlistId, value);
                    if (playlistId == selectedPlaylistId) {
                        selectedPlaylistName = value;
                        binding.toolbar.setTitle(value);
                    }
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
        if (binding.toolbar.getMenu().findItem(R.id.action_rename_playlist) != null) {
            binding.toolbar.getMenu().findItem(R.id.action_rename_playlist).setVisible(true);
        }
        if (binding.toolbar.getMenu().findItem(R.id.action_delete_playlist) != null) {
            binding.toolbar.getMenu().findItem(R.id.action_delete_playlist).setVisible(true);
        }
        binding.detailHint.setVisibility(trackCount > 0 ? View.VISIBLE : View.GONE);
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
        if (binding.toolbar.getMenu().findItem(R.id.action_rename_playlist) != null) {
            binding.toolbar.getMenu().findItem(R.id.action_rename_playlist).setVisible(false);
        }
        if (binding.toolbar.getMenu().findItem(R.id.action_delete_playlist) != null) {
            binding.toolbar.getMenu().findItem(R.id.action_delete_playlist).setVisible(false);
        }
        binding.detailHint.setVisibility(View.GONE);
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
        binding.detailHint.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onPlaylistClick(PlaylistWithCount item) {
        showDetail(item);
    }

    @Override
    public void onPlaylistMore(PlaylistWithCount item) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(item.playlist.name)
                .setItems(
                        new CharSequence[]{
                                getString(R.string.rename_playlist),
                                getString(R.string.delete_playlist)
                        },
                        (dialog, which) -> {
                            if (which == 0) {
                                showRenameDialog(item.playlist.id, item.playlist.name);
                            } else {
                                confirmDeletePlaylist(item.playlist.id, item.playlist.name);
                            }
                        }
                )
                .show();
    }

    private void confirmDeletePlaylist(long playlistId, String playlistName) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.delete_playlist)
                .setMessage(getString(R.string.delete_playlist_confirm, playlistName))
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    viewModel.deletePlaylist(playlistId);
                    if (playlistId == selectedPlaylistId) {
                        showList();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onTrackClick(int position) {
        List<Track> tracks = trackAdapter.getItems();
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

    private static List<Long> idsOf(List<Track> tracks) {
        List<Long> ids = new ArrayList<>();
        if (tracks != null) {
            for (Track track : tracks) {
                ids.add(track.id);
            }
        }
        return ids;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

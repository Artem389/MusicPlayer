package com.artem389.musicplayer.ui;

import android.Manifest;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.PendingIntent;
import android.app.RecoverableSecurityException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.artem389.musicplayer.MainActivity;
import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.AudioScanner;
import com.artem389.musicplayer.data.CoverLoader;
import com.artem389.musicplayer.data.LibraryQuery;
import com.artem389.musicplayer.data.Playlist;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.FragmentLibraryBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public class LibraryFragment extends Fragment implements TrackAdapter.Listener {
    private static final int ID_FAVORITES = 1;
    private static final int ID_RESET = 2;
    private static final int ID_ALL_AUTHORS = 500;
    private static final int ID_AUTHOR_BASE = 1000;
    private static final int ID_SORT_BASE = 2000;
    private static final int ID_DATE_FIELD_BASE = 3000;
    private static final int ID_DATE_PRESET_BASE = 4000;

    private FragmentLibraryBinding binding;
    private LibraryViewModel viewModel;
    private TrackAdapter adapter;
    private int lastTrackCount;
    private List<String> authors = new ArrayList<>();
    private List<Playlist> playlists = new ArrayList<>();
    private Track pendingDeleteTrack;
    private Track pendingRenameTrack;
    private String pendingRenameName;
    private MenuItem scanningMenuItem;
    private long pendingScrollTrackId = -1L;
    private static boolean permissionRequested;

    private final ActivityResultLauncher<String> audioPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        if (granted) {
                            viewModel.scan();
                        }
                        updateEmptyState();
                    }
            );

    private final ActivityResultLauncher<IntentSenderRequest> deleteLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartIntentSenderForResult(),
                    result -> {
                        Track track = pendingDeleteTrack;
                        pendingDeleteTrack = null;
                        if (track == null) {
                            return;
                        }
                        if (result.getResultCode() == Activity.RESULT_OK) {
                            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                                deleteDirectly(track);
                            } else {
                                onTrackDeleted(track);
                            }
                        }
                    }
            );

    private final ActivityResultLauncher<IntentSenderRequest> renameLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartIntentSenderForResult(),
                    result -> {
                        Track track = pendingRenameTrack;
                        String name = pendingRenameName;
                        pendingRenameTrack = null;
                        pendingRenameName = null;
                        if (track != null && name != null && result.getResultCode() == Activity.RESULT_OK) {
                            renameDirectly(track, name);
                        }
                    }
            );

    private final ActivityResultLauncher<String> writePermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        Track deleteTrack = pendingDeleteTrack;
                        Track renameTrack = pendingRenameTrack;
                        String renameName = pendingRenameName;
                        pendingDeleteTrack = null;
                        pendingRenameTrack = null;
                        pendingRenameName = null;
                        if (!granted) {
                            Toast.makeText(
                                    requireContext(),
                                    renameTrack != null
                                            ? R.string.rename_failed
                                            : R.string.delete_failed,
                                    Toast.LENGTH_SHORT
                            ).show();
                        } else if (deleteTrack != null) {
                            deleteDirectly(deleteTrack);
                        } else if (renameTrack != null && renameName != null) {
                            renameDirectly(renameTrack, renameName);
                        }
                    }
            );

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentLibraryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);

        binding.toolbar.setTitle(R.string.app_name);
        binding.toolbar.inflateMenu(R.menu.library_menu);
        setupToolbarMenu();

        adapter = new TrackAdapter(this, CoverLoader.get(requireContext()));
        binding.tracksList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.tracksList.setAdapter(adapter);
        binding.swipeRefresh.setColorSchemeResources(R.color.accent);
        binding.swipeRefresh.setOnChildScrollUpCallback((parent, child) ->
                binding.tracksList.canScrollVertically(-1));
        binding.swipeRefresh.setOnRefreshListener(this::refreshLibrary);

        binding.tabs.addTab(binding.tabs.newTab());
        binding.tabs.addTab(binding.tabs.newTab());
        binding.tabs.addTab(binding.tabs.newTab());
        binding.tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                viewModel.setCategory(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        binding.permissionButton.setOnClickListener(v -> requestAudioPermission());

        viewModel.getTracks().observe(getViewLifecycleOwner(), tracks -> {
            lastTrackCount = tracks == null ? 0 : tracks.size();
            adapter.submitList(tracks, this::scrollToPendingTrack);
            updateEmptyState();
        });
        viewModel.getTotalCount().observe(getViewLifecycleOwner(), count -> {
            binding.totalText.setText(getString(R.string.total_files, count == null ? 0 : count));
        });
        viewModel.getCountMusic().observe(getViewLifecycleOwner(), count ->
                setTabTitle(Track.CATEGORY_MUSIC, R.string.tab_music, count)
        );
        viewModel.getCountHidden().observe(getViewLifecycleOwner(), count ->
                setTabTitle(Track.CATEGORY_HIDDEN, R.string.tab_hidden, count)
        );
        viewModel.getCountOther().observe(getViewLifecycleOwner(), count ->
                setTabTitle(Track.CATEGORY_OTHER, R.string.tab_other, count)
        );
        viewModel.getScanning().observe(getViewLifecycleOwner(), scanning -> {
            boolean visible = Boolean.TRUE.equals(scanning);
            if (scanningMenuItem != null) {
                scanningMenuItem.setVisible(visible);
            }
            if (!visible && binding != null) {
                binding.swipeRefresh.setRefreshing(false);
            }
            updateEmptyState();
        });
        viewModel.getAuthors().observe(getViewLifecycleOwner(), values -> {
            authors = values == null ? new ArrayList<>() : new ArrayList<>(values);
        });
        viewModel.getPlaylists().observe(getViewLifecycleOwner(), values -> {
            playlists = values == null ? new ArrayList<>() : new ArrayList<>(values);
        });

        if (!hasAudioPermission() && !permissionRequested) {
            permissionRequested = true;
            requestAudioPermission();
        }
        updateEmptyState();
        if (requireActivity() instanceof MainActivity) {
            long pendingId = ((MainActivity) requireActivity()).consumePendingShowTrackId();
            if (pendingId > 0) {
                showTrack(pendingId);
            }
        }
    }

    private void setupToolbarMenu() {
        Menu menu = binding.toolbar.getMenu();
        scanningMenuItem = menu.findItem(R.id.action_scanning);
        if (scanningMenuItem != null) {
            View actionView = scanningMenuItem.getActionView();
            ProgressBar progress = actionView instanceof ProgressBar
                    ? (ProgressBar) actionView
                    : new ProgressBar(requireContext());
            if (actionView == null) {
                scanningMenuItem.setActionView(progress);
            }
            int size = Math.round(24 * getResources().getDisplayMetrics().density);
            progress.setLayoutParams(new Toolbar.LayoutParams(size, size));
            progress.setIndeterminateTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.accent))
            );
            scanningMenuItem.setVisible(false);
        }

        MenuItem searchItem = menu.findItem(R.id.action_search);
        if (searchItem != null) {
            View actionView = searchItem.getActionView();
            if (actionView instanceof SearchView) {
                SearchView searchView = (SearchView) actionView;
                searchView.setQueryHint(getString(R.string.search_hint));
                searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                    @Override
                    public boolean onQueryTextSubmit(String query) {
                        viewModel.setSearch(query);
                        searchView.clearFocus();
                        return true;
                    }

                    @Override
                    public boolean onQueryTextChange(String newText) {
                        viewModel.setSearch(newText);
                        return true;
                    }
                });
                searchView.setOnCloseListener(() -> {
                    viewModel.setSearch("");
                    return false;
                });
            }
        }

        MenuItem filterItem = menu.findItem(R.id.action_filter);
        if (filterItem != null) {
            filterItem.setOnMenuItemClickListener(item -> {
                showFilterMenu();
                return true;
            });
        }

        MenuItem waveItem = menu.findItem(R.id.action_wave);
        if (waveItem != null) {
            waveItem.setOnMenuItemClickListener(item -> {
                if (requireActivity() instanceof MainActivity) {
                    ((MainActivity) requireActivity()).startWave();
                }
                return true;
            });
        }
    }

    private void showFilterMenu() {
        LibraryQuery query = viewModel.getCurrentQuery();
        PopupMenu popup = new PopupMenu(requireContext(), binding.toolbar);
        Menu menu = popup.getMenu();

        menu.add(0, ID_FAVORITES, 0, R.string.filter_favorites)
                .setCheckable(true)
                .setChecked(query.favoritesOnly);

        SubMenu sortMenu = menu.addSubMenu(0, 0, 1, R.string.filter_sort);
        addSortItem(sortMenu, 0, R.string.sort_default, query.sortMode);
        addSortItem(sortMenu, 1, R.string.sort_cyrillic_first, query.sortMode);
        addSortItem(sortMenu, 2, R.string.sort_latin_first, query.sortMode);
        addSortItem(sortMenu, 3, R.string.sort_date_added_new, query.sortMode);
        addSortItem(sortMenu, 5, R.string.sort_date_added_old, query.sortMode);
        addSortItem(sortMenu, 4, R.string.sort_date_modified_new, query.sortMode);
        addSortItem(sortMenu, 6, R.string.sort_date_modified_old, query.sortMode);

        SubMenu authorMenu = menu.addSubMenu(0, 0, 2, R.string.filter_author);
        authorMenu.add(0, ID_ALL_AUTHORS, 0, R.string.filter_all_authors)
                .setCheckable(true)
                .setChecked(query.author == null || query.author.isEmpty());
        for (int i = 0; i < authors.size(); i++) {
            String author = authors.get(i);
            MenuItem item = authorMenu.add(0, ID_AUTHOR_BASE + i, i + 1, author);
            item.setCheckable(true);
            item.setChecked(author.equals(query.author));
        }

        SubMenu dateMenu = menu.addSubMenu(0, 0, 3, R.string.filter_date);
        dateMenu.add(0, ID_DATE_FIELD_BASE, 0, R.string.date_added)
                .setCheckable(true)
                .setChecked(query.dateField == 0);
        dateMenu.add(0, ID_DATE_FIELD_BASE + 1, 1, R.string.date_modified)
                .setCheckable(true)
                .setChecked(query.dateField == 1);
        dateMenu.add(0, ID_DATE_PRESET_BASE, 2, R.string.date_all);
        dateMenu.add(0, ID_DATE_PRESET_BASE + 1, 3, R.string.date_today);
        dateMenu.add(0, ID_DATE_PRESET_BASE + 2, 4, R.string.date_7_days);
        dateMenu.add(0, ID_DATE_PRESET_BASE + 3, 5, R.string.date_30_days);
        dateMenu.add(0, ID_DATE_PRESET_BASE + 4, 6, R.string.date_year);
        dateMenu.add(0, ID_DATE_PRESET_BASE + 5, 7, R.string.date_custom);

        menu.add(0, ID_RESET, 5, R.string.filter_reset);

        popup.setOnMenuItemClickListener(this::onFilterMenuItemSelected);
        popup.show();
    }

    private void addSortItem(SubMenu menu, int mode, int titleRes, int currentMode) {
        MenuItem item = menu.add(0, ID_SORT_BASE + mode, mode, titleRes);
        item.setCheckable(true);
        item.setChecked(currentMode == mode);
    }

    private boolean onFilterMenuItemSelected(MenuItem item) {
        int id = item.getItemId();
        LibraryQuery query = viewModel.getCurrentQuery();

        if (id == ID_FAVORITES) {
            viewModel.setFavoritesOnly(!query.favoritesOnly);
            return true;
        }
        if (id == ID_RESET) {
            viewModel.resetFilters();
            return true;
        }
        if (id >= ID_SORT_BASE && id < ID_SORT_BASE + 100) {
            viewModel.setSortMode(id - ID_SORT_BASE);
            return true;
        }
        if (id == ID_ALL_AUTHORS) {
            viewModel.setAuthor("");
            return true;
        }
        if (id >= ID_AUTHOR_BASE && id < ID_AUTHOR_BASE + authors.size()) {
            viewModel.setAuthor(authors.get(id - ID_AUTHOR_BASE));
            return true;
        }
        if (id >= ID_DATE_FIELD_BASE && id < ID_DATE_FIELD_BASE + 2) {
            viewModel.setDateField(id - ID_DATE_FIELD_BASE);
            return true;
        }
        if (id >= ID_DATE_PRESET_BASE && id < ID_DATE_PRESET_BASE + 6) {
            applyDatePreset(id - ID_DATE_PRESET_BASE);
            return true;
        }
        return false;
    }

    private void applyDatePreset(int preset) {
        long now = System.currentTimeMillis();
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        long startOfToday = calendar.getTimeInMillis();

        switch (preset) {
            case 0:
                viewModel.setDateRange(0L, Long.MAX_VALUE);
                break;
            case 1:
                viewModel.setDateRange(startOfToday, now);
                break;
            case 2:
                viewModel.setDateRange(now - 7L * 24L * 60L * 60L * 1000L, now);
                break;
            case 3:
                viewModel.setDateRange(now - 30L * 24L * 60L * 60L * 1000L, now);
                break;
            case 4:
                viewModel.setDateRange(now - 365L * 24L * 60L * 60L * 1000L, now);
                break;
            case 5:
                openDateRangePicker();
                break;
            default:
                break;
        }
    }

    private void openDateRangePicker() {
        Calendar now = Calendar.getInstance();
        DatePickerDialog fromDialog = new DatePickerDialog(
                requireContext(),
                (view, year, month, dayOfMonth) -> {
                    Calendar from = Calendar.getInstance();
                    from.set(year, month, dayOfMonth, 0, 0, 0);
                    from.set(Calendar.MILLISECOND, 0);

                    DatePickerDialog toDialog = new DatePickerDialog(
                            requireContext(),
                            (view2, year2, month2, day2) -> {
                                Calendar to = Calendar.getInstance();
                                to.set(year2, month2, day2, 23, 59, 59);
                                to.set(Calendar.MILLISECOND, 999);
                                if (to.before(from)) {
                                    Toast.makeText(
                                            requireContext(),
                                            R.string.range_invalid,
                                            Toast.LENGTH_SHORT
                                    ).show();
                                    return;
                                }
                                viewModel.setDateRange(from.getTimeInMillis(), to.getTimeInMillis());
                            },
                            now.get(Calendar.YEAR),
                            now.get(Calendar.MONTH),
                            now.get(Calendar.DAY_OF_MONTH)
                    );
                    toDialog.show();
                },
                now.get(Calendar.YEAR),
                now.get(Calendar.MONTH),
                now.get(Calendar.DAY_OF_MONTH)
        );
        fromDialog.show();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null && hasAudioPermission()) {
            viewModel.scan();
        }
        updateEmptyState();
    }

    private void setTabTitle(int index, int titleRes, Integer count) {
        if (binding == null) {
            return;
        }
        TabLayout.Tab tab = binding.tabs.getTabAt(index);
        if (tab != null) {
            tab.setText(getString(titleRes) + " " + (count == null ? 0 : count));
        }
    }

    private String requiredAudioPermission() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasAudioPermission() {
        return ContextCompat.checkSelfPermission(requireContext(), requiredAudioPermission())
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAudioPermission() {
        audioPermissionLauncher.launch(requiredAudioPermission());
    }

    private void refreshLibrary() {
        if (!hasAudioPermission()) {
            binding.swipeRefresh.setRefreshing(false);
            requestAudioPermission();
            return;
        }
        viewModel.rescan();
    }

    private void updateEmptyState() {
        if (binding == null || adapter == null) {
            return;
        }
        boolean scanning = Boolean.TRUE.equals(viewModel.getScanning().getValue());
        boolean hasPermission = hasAudioPermission();
        int itemCount = lastTrackCount;

        if (!hasPermission) {
            binding.tracksList.setVisibility(View.GONE);
            binding.emptyState.setVisibility(View.VISIBLE);
            binding.emptyTitle.setText(R.string.permission_needed);
            binding.emptyHint.setText(R.string.permission_denied);
            binding.permissionButton.setVisibility(View.VISIBLE);
            return;
        }

        if (itemCount == 0 && !scanning) {
            binding.tracksList.setVisibility(View.GONE);
            binding.emptyState.setVisibility(View.VISIBLE);
            binding.emptyTitle.setText(R.string.empty_library);
            binding.emptyHint.setText(R.string.empty_library_hint);
            binding.permissionButton.setVisibility(View.GONE);
        } else if (scanning) {
            binding.tracksList.setVisibility(itemCount > 0 ? View.VISIBLE : View.GONE);
            binding.emptyState.setVisibility(View.GONE);
        } else {
            binding.tracksList.setVisibility(View.VISIBLE);
            binding.emptyState.setVisibility(View.GONE);
            binding.permissionButton.setVisibility(View.GONE);
        }
    }

    public void showTrack(long trackId) {
        if (viewModel == null) {
            pendingScrollTrackId = trackId;
            return;
        }
        viewModel.loadTrack(trackId, track -> {
            if (binding == null) {
                return;
            }
            if (track == null) {
                Toast.makeText(requireContext(), R.string.track_not_found, Toast.LENGTH_SHORT)
                        .show();
                return;
            }
            pendingScrollTrackId = track.id;
            viewModel.focusTrack(track);
        });
    }

    private void scrollToPendingTrack() {
        if (pendingScrollTrackId <= 0 || adapter == null) {
            return;
        }
        List<Track> tracks = adapter.getCurrentList();
        int index = -1;
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id == pendingScrollTrackId) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return;
        }
        final int target = index;
        binding.tracksList.post(() -> {
            LinearLayoutManager manager = (LinearLayoutManager) binding.tracksList
                    .getLayoutManager();
            if (manager != null) {
                manager.scrollToPositionWithOffset(target, 0);
            }
            pendingScrollTrackId = -1L;
        });
    }

    @Override
    public void onTrackClick(int position) {
        List<Track> tracks = adapter.getCurrentList();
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
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_track_actions, null);
        LinearLayout container = content.findViewById(R.id.actionsContainer);
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(track.title)
                .setView(content)
                .setNegativeButton(R.string.cancel, null)
                .create();

        addActionSection(container, R.string.track_actions_playlists);
        if (track.category == Track.CATEGORY_MUSIC) {
            addAction(container, dialog, R.string.hide_track,
                    () -> viewModel.moveToCategory(track, Track.CATEGORY_HIDDEN));
            addAction(container, dialog, R.string.move_to_other,
                    () -> viewModel.moveToCategory(track, Track.CATEGORY_OTHER));
        } else if (track.category == Track.CATEGORY_HIDDEN) {
            addAction(container, dialog, R.string.show_in_music,
                    () -> viewModel.moveToCategory(track, Track.CATEGORY_MUSIC));
            addAction(container, dialog, R.string.move_to_other,
                    () -> viewModel.moveToCategory(track, Track.CATEGORY_OTHER));
        } else {
            addAction(container, dialog, R.string.restore_music,
                    () -> viewModel.moveToCategory(track, Track.CATEGORY_MUSIC));
            addAction(container, dialog, R.string.hide_track,
                    () -> viewModel.moveToCategory(track, Track.CATEGORY_HIDDEN));
        }
        addAction(container, dialog, R.string.add_to_playlist,
                () -> showAddToPlaylistDialog(track));

        addActionSection(container, R.string.track_actions_interaction);
        addAction(container, dialog, R.string.share, () -> shareTrack(track));
        addAction(container, dialog, R.string.rename_track, () -> showRenameDialog(track));
        addAction(container, dialog, R.string.delete_track, () -> confirmDeleteTrack(track));

        addActionSection(container, R.string.track_actions_path);
        addAction(container, dialog, R.string.path_title, () -> showPath(track));
        dialog.show();
    }

    private void addActionSection(LinearLayout container, int titleRes) {
        TextView header = new TextView(requireContext());
        header.setText(titleRes);
        header.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent));
        header.setTextSize(12);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        int padding = Math.round(12 * getResources().getDisplayMetrics().density);
        header.setPadding(padding, padding, padding, padding / 3);
        container.addView(header);
    }

    private void addAction(
            LinearLayout container,
            AlertDialog dialog,
            int titleRes,
            Runnable action
    ) {
        TextView row = new TextView(requireContext());
        row.setText(titleRes);
        row.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        row.setTextSize(16);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int horizontal = Math.round(16 * getResources().getDisplayMetrics().density);
        int vertical = Math.round(12 * getResources().getDisplayMetrics().density);
        row.setPadding(horizontal, vertical, horizontal, vertical);
        TypedValue background = new TypedValue();
        requireContext().getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground,
                background,
                true
        );
        row.setBackgroundResource(background.resourceId);
        row.setOnClickListener(view -> {
            dialog.dismiss();
            action.run();
        });
        container.addView(row);
    }

    private void showAddToPlaylistDialog(Track track) {
        if (playlists.isEmpty()) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.no_playlists)
                    .setMessage(R.string.no_playlists_hint)
                    .setPositiveButton(R.string.cancel, null)
                    .show();
            return;
        }

        CharSequence[] names = new CharSequence[playlists.size()];
        for (int i = 0; i < playlists.size(); i++) {
            names[i] = playlists.get(i).name;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.add_to_playlist)
                .setItems(names, (dialog, which) -> {
                    viewModel.addToPlaylist(playlists.get(which).id, track.id);
                    Toast.makeText(requireContext(), R.string.added_to_playlist, Toast.LENGTH_SHORT)
                            .show();
                })
                .show();
    }

    private void shareTrack(Track track) {
        Uri uri = Uri.parse(track.contentUri);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(track.mimeType == null || track.mimeType.isEmpty()
                ? "audio/*"
                : track.mimeType);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(ClipData.newRawUri("audio", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, getString(R.string.share_audio)));
    }

    private void showPath(Track track) {
        String path = (track.relativePath == null ? "" : track.relativePath) + track.displayName;
        String message = path + "\n\n" + track.contentUri;
        View actions = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_path_actions, null);
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.path_title)
                .setMessage(message)
                .setView(actions)
                .create();
        actions.findViewById(R.id.openInExplorerAction).setOnClickListener(view -> {
            dialog.dismiss();
            openInExplorer(track);
        });
        actions.findViewById(R.id.copyPathAction).setOnClickListener(view -> {
            dialog.dismiss();
            copyPath(path);
        });
        actions.findViewById(R.id.cancelPathAction).setOnClickListener(view -> dialog.dismiss());
        dialog.show();
    }

    private void copyPath(String path) {
        ClipboardManager clipboard = (ClipboardManager) requireContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("path", path));
            Toast.makeText(requireContext(), R.string.path_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void openInExplorer(Track track) {
        String volume = track.volumeName == null ? "" : track.volumeName;
        if ("external_primary".equals(volume) || "external".equals(volume) || volume.isEmpty()) {
            volume = "primary";
        }
        String relative = track.relativePath == null ? "" : track.relativePath;
        if (relative.startsWith("/")) {
            String root = Environment.getExternalStorageDirectory().getAbsolutePath();
            if (relative.startsWith(root)) {
                relative = relative.substring(root.length());
            }
        }
        relative = relative.replace('\\', '/');
        while (relative.startsWith("/")) {
            relative = relative.substring(1);
        }
        while (relative.endsWith("/")) {
            relative = relative.substring(0, relative.length() - 1);
        }
        String documentId = relative.isEmpty() ? volume + ":" : volume + ":" + relative;
        Uri folderUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                documentId
        );
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(folderUri, DocumentsContract.Document.MIME_TYPE_DIR);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
        } catch (RuntimeException exception) {
            Toast.makeText(requireContext(), R.string.explorer_unavailable, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    private void showRenameDialog(Track track) {
        String currentName = track.displayName == null ? "" : track.displayName;
        String extension = AudioScanner.extensionOfFile(currentName);
        String baseName = AudioScanner.baseName(currentName);
        EditText input = new EditText(requireContext());
        input.setHint(R.string.rename_track_hint);
        input.setSingleLine(true);
        input.setText(baseName);
        input.setSelection(input.getText().length());

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.rename_track)
                .setView(input)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.rename_by_metadata, null);
        if (!extension.isEmpty()) {
            builder.setMessage(getString(R.string.rename_track_note, "." + extension));
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
            String metadataName = metadataName(track);
            if (metadataName.isEmpty()) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            input.setText(metadataName);
            input.setSelection(input.getText().length());
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = input.getText() == null ? "" : input.getText().toString().trim();
            if (value.contains("/") || value.contains("\\") || value.isEmpty()
                    || value.equals(".") || value.equals("..")) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            String suffix = extension.isEmpty() ? "" : "." + extension;
            if (!suffix.isEmpty() && value.toLowerCase(java.util.Locale.ROOT).endsWith(suffix)) {
                value = value.substring(0, value.length() - suffix.length()).trim();
            }
            if (value.isEmpty()) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            String newName = value + suffix;
            if (newName.equals(currentName)) {
                dialog.dismiss();
                return;
            }
            dialog.dismiss();
            requestRename(track, newName);
        });
    }

    private String metadataName(Track track) {
        String artist = track.artist == null ? "" : track.artist.trim();
        String title = track.title == null ? "" : track.title.trim();
        boolean hasArtist = !artist.isEmpty() && !artist.equals(getString(R.string.unknown_artist));
        String value;
        if (hasArtist && !title.isEmpty()) {
            value = artist + " - " + title;
        } else if (!title.isEmpty()) {
            value = title;
        } else {
            value = artist;
        }
        return value.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    private void requestRename(Track track, String newName) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED) {
                pendingRenameTrack = track;
                pendingRenameName = newName;
                writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            } else {
                renameDirectly(track, newName);
            }
            return;
        }

        Uri uri = Uri.parse(track.contentUri);
        try {
            if (updateDisplayName(uri, newName)) {
                onRenamed(track);
                return;
            }
        } catch (RecoverableSecurityException exception) {
            pendingRenameTrack = track;
            pendingRenameName = newName;
            renameLauncher.launch(new IntentSenderRequest.Builder(
                    exception.getUserAction().getActionIntent().getIntentSender()
            ).build());
            return;
        } catch (SecurityException exception) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
                return;
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                PendingIntent writeRequest = MediaStore.createWriteRequest(
                        requireContext().getContentResolver(),
                        Collections.singletonList(uri)
                );
                pendingRenameTrack = track;
                pendingRenameName = newName;
                renameLauncher.launch(
                        new IntentSenderRequest.Builder(writeRequest.getIntentSender()).build()
                );
            } catch (RuntimeException exception) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
    }

    private void renameDirectly(Track track, String newName) {
        try {
            if (updateDisplayName(Uri.parse(track.contentUri), newName)) {
                onRenamed(track);
            } else {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
            }
        } catch (SecurityException exception) {
            Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean updateDisplayName(Uri uri, String newName) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, newName);
        return requireContext().getContentResolver().update(uri, values, null, null) > 0;
    }

    private void onRenamed(Track track) {
        Toast.makeText(requireContext(), R.string.renamed, Toast.LENGTH_SHORT).show();
        viewModel.rescan();
    }

    private void confirmDeleteTrack(Track track) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.delete_track)
                .setMessage(getString(R.string.delete_track_confirm, track.title))
                .setPositiveButton(R.string.delete, (dialog, which) -> requestDelete(track))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void requestDelete(Track track) {
        Uri uri = Uri.parse(track.contentUri);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                PendingIntent deleteRequest = MediaStore.createDeleteRequest(
                        requireContext().getContentResolver(),
                        Collections.singletonList(uri)
                );
                pendingDeleteTrack = track;
                deleteLauncher.launch(
                        new IntentSenderRequest.Builder(deleteRequest.getIntentSender()).build()
                );
            } catch (RuntimeException exception) {
                Toast.makeText(requireContext(), R.string.delete_failed, Toast.LENGTH_SHORT)
                        .show();
            }
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            try {
                int rows = requireContext().getContentResolver().delete(uri, null, null);
                if (rows > 0) {
                    onTrackDeleted(track);
                } else {
                    Toast.makeText(requireContext(), R.string.delete_failed, Toast.LENGTH_SHORT)
                            .show();
                }
            } catch (RecoverableSecurityException exception) {
                pendingDeleteTrack = track;
                deleteLauncher.launch(new IntentSenderRequest.Builder(
                        exception.getUserAction().getActionIntent().getIntentSender()
                ).build());
            } catch (SecurityException exception) {
                Toast.makeText(requireContext(), R.string.delete_failed, Toast.LENGTH_SHORT)
                        .show();
            }
        } else {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED) {
                pendingDeleteTrack = track;
                writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            } else {
                deleteDirectly(track);
            }
        }
    }

    private void deleteDirectly(Track track) {
        try {
            int rows = requireContext().getContentResolver().delete(
                    Uri.parse(track.contentUri),
                    null,
                    null
            );
            if (rows > 0) {
                onTrackDeleted(track);
            } else {
                Toast.makeText(requireContext(), R.string.delete_failed, Toast.LENGTH_SHORT)
                        .show();
            }
        } catch (SecurityException exception) {
            Toast.makeText(requireContext(), R.string.delete_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void onTrackDeleted(Track track) {
        viewModel.deleteTrack(track.id);
        Toast.makeText(requireContext(), R.string.deleted, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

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
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.Formatter;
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
import com.artem389.musicplayer.data.MetadataEditor;
import com.artem389.musicplayer.data.Playlist;
import com.artem389.musicplayer.data.Track;
import com.artem389.musicplayer.databinding.FragmentLibraryBinding;
import com.artem389.musicplayer.playback.PlaybackHelper;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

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
    private TrackEdit pendingEdit;
    private MetadataEditor metadataEditor;
    private MenuItem scanningMenuItem;
    private long pendingScrollTrackId = -1L;
    private static boolean permissionRequested;

    private static class TrackEdit {
        Track track;
        String newName;
        String title;
        String artist;
        String album;
        boolean metadataChanged;
    }

    private static class MetadataInputs {
        EditText title;
        EditText artist;
        EditText album;
    }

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
                        TrackEdit edit = pendingEdit;
                        pendingEdit = null;
                        if (edit != null && result.getResultCode() == Activity.RESULT_OK) {
                            performEdit(edit);
                        }
                    }
            );

    private final ActivityResultLauncher<String> writePermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        Track deleteTrack = pendingDeleteTrack;
                        TrackEdit edit = pendingEdit;
                        pendingDeleteTrack = null;
                        pendingEdit = null;
                        if (!granted) {
                            int message = edit != null
                                    ? (edit.metadataChanged
                                            ? R.string.metadata_failed
                                            : R.string.rename_failed)
                                    : (deleteTrack != null
                                            ? R.string.delete_failed
                                            : R.string.rename_failed);
                            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT)
                                    .show();
                        } else if (deleteTrack != null) {
                            deleteDirectly(deleteTrack);
                        } else if (edit != null) {
                            performEdit(edit);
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
        metadataEditor = new MetadataEditor(requireContext());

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
        if (track.category == Track.CATEGORY_MUSIC) {
            addActionSection(container, R.string.track_actions_wave);
            addAction(container, dialog,
                    track.waveExcluded ? R.string.wave_include : R.string.wave_exclude,
                    () -> toggleWaveExclusion(track));
        }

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

    private void toggleWaveExclusion(Track track) {
        boolean excluded = !track.waveExcluded;
        viewModel.setWaveExcluded(track.id, excluded);
        if (excluded && requireActivity() instanceof MainActivity) {
            ((MainActivity) requireActivity()).removeTrackFromWave(track.id);
        }
        Toast.makeText(
                requireContext(),
                excluded ? R.string.wave_excluded_toast : R.string.wave_included_toast,
                Toast.LENGTH_SHORT
        ).show();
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
        String baseName = AudioScanner.baseName(currentName)
                .replace('\n', ' ')
                .replace('\r', ' ');

        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_rename_track, null);
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        ViewGroup.LayoutParams contentParams = content.getLayoutParams();
        if (contentParams == null) {
            contentParams = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    maxHeight
            );
        } else {
            contentParams.height = maxHeight;
        }
        content.setLayoutParams(contentParams);

        EditText nameInput = content.findViewById(R.id.renameName);
        nameInput.setFilters(new InputFilter[]{
                (source, start, end, dest, dstart, dend) ->
                        source.subSequence(start, end).toString()
                                .replace('\n', ' ')
                                .replace('\r', ' ')
        });
        nameInput.setText(baseName);
        nameInput.setSelection(nameInput.getText().length());
        MetadataInputs metadata = addMetadataRows(
                content.findViewById(R.id.renameMetadataContainer),
                track
        );

        final String suffix = extension.isEmpty() ? "" : "." + extension;
        TextView preview = content.findViewById(R.id.renamePreview);
        final Runnable updatePreview = () -> {
            String value = textOf(nameInput);
            preview.setText(getString(R.string.rename_preview, value + suffix));
        };
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updatePreview.run();
            }
        };
        nameInput.addTextChangedListener(watcher);
        updatePreview.run();

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.rename_track)
                .setView(content);
        AlertDialog dialog = builder.create();
        dialog.show();
        View cancelButton = content.findViewById(R.id.renameCancel);
        View saveButton = content.findViewById(R.id.renameSave);
        cancelButton.setOnClickListener(view -> dialog.dismiss());
        saveButton.setOnClickListener(view -> {
            String value = textOf(nameInput).replace('\n', ' ').replace('\r', ' ');
            if (value.contains("/") || value.contains("\\") || value.isEmpty()
                    || value.equals(".") || value.equals("..")) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT)
                        .show();
                return;
            }
            if (!suffix.isEmpty()
                    && value.toLowerCase(Locale.ROOT).endsWith(suffix.toLowerCase(Locale.ROOT))) {
                value = value.substring(0, value.length() - suffix.length()).trim();
            }
            if (value.isEmpty()) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT)
                        .show();
                return;
            }
            String newName = value + suffix;

            String newTitle = textOf(metadata.title).replace('\n', ' ').replace('\r', ' ');
            String newArtist = textOf(metadata.artist).replace('\n', ' ').replace('\r', ' ');
            String newAlbum = textOf(metadata.album).replace('\n', ' ').replace('\r', ' ');
            boolean metadataChanged =
                    !newTitle.equals(displayableTitle(track))
                            || !newArtist.equals(displayableArtist(track))
                            || !newAlbum.equals(displayableAlbum(track));
            boolean nameChanged = !newName.equals(currentName);
            if (!nameChanged && !metadataChanged) {
                dialog.dismiss();
                return;
            }
            dialog.dismiss();
            TrackEdit edit = new TrackEdit();
            edit.track = track;
            edit.newName = nameChanged ? newName : null;
            edit.title = newTitle;
            edit.artist = newArtist;
            edit.album = newAlbum;
            edit.metadataChanged = metadataChanged;
            requestEdit(edit);
        });
    }

    private static String textOf(EditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }

    private String displayableTitle(Track track) {
        String title = track.title == null ? "" : track.title.trim();
        if (title.isEmpty() || title.equals("Без названия")) {
            return "";
        }
        return title;
    }

    private String displayableArtist(Track track) {
        String artist = track.artist == null ? "" : track.artist.trim();
        if (artist.isEmpty() || artist.equals(getString(R.string.unknown_artist))) {
            return "";
        }
        return artist;
    }

    private String displayableAlbum(Track track) {
        return track.album == null ? "" : track.album.trim();
    }

    private MetadataInputs addMetadataRows(LinearLayout container, Track track) {
        MetadataInputs inputs = new MetadataInputs();
        inputs.title = addEditableMetadataRow(
                container,
                R.string.meta_title,
                displayableTitle(track)
        );
        inputs.artist = addEditableMetadataRow(
                container,
                R.string.meta_artist,
                displayableArtist(track)
        );
        inputs.album = addEditableMetadataRow(
                container,
                R.string.meta_album,
                displayableAlbum(track)
        );
        addMetadataRow(
                container,
                R.string.meta_genre,
                track.genre == null ? "" : track.genre.trim()
        );
        addMetadataRow(
                container,
                R.string.meta_duration,
                track.duration > 0 ? PlaybackHelper.formatDuration(track.duration) : ""
        );
        addMetadataRow(
                container,
                R.string.meta_size,
                track.size > 0
                        ? Formatter.formatShortFileSize(requireContext(), track.size)
                        : ""
        );
        SimpleDateFormat dateFormat = new SimpleDateFormat(
                "dd.MM.yyyy HH:mm",
                Locale.getDefault()
        );
        addMetadataRow(
                container,
                R.string.date_added,
                track.dateAdded > 0 ? dateFormat.format(new Date(track.dateAdded)) : ""
        );
        addMetadataRow(
                container,
                R.string.date_modified,
                track.dateModified > 0 ? dateFormat.format(new Date(track.dateModified)) : ""
        );
        addMetadataRow(
                container,
                R.string.meta_mime,
                track.mimeType == null ? "" : track.mimeType.trim()
        );
        addMetadataRow(
                container,
                R.string.meta_file,
                track.displayName == null ? "" : track.displayName.trim()
        );
        String path = (track.relativePath == null ? "" : track.relativePath)
                + (track.displayName == null ? "" : track.displayName);
        addMetadataRow(container, R.string.meta_path, path.trim());
        return inputs;
    }

    private EditText addEditableMetadataRow(
            LinearLayout container,
            int labelRes,
            String value
    ) {
        EditText input = new EditText(requireContext());
        input.setText(value == null ? "" : value);
        input.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        input.setTextSize(13);
        input.setSingleLine(false);
        input.setMaxLines(3);
        input.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
        input.setPadding(0, 0, 0, 0);
        input.setBackgroundTintList(
                ColorStateList.valueOf(
                        ContextCompat.getColor(requireContext(), R.color.accent)
                )
        );
        addMetadataRowView(container, labelRes, input, 1.6f);
        return input;
    }

    private void addMetadataRow(LinearLayout container, int labelRes, String value) {
        TextView valueView = new TextView(requireContext());
        valueView.setText(value == null ? "" : value);
        valueView.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
        valueView.setTextSize(13);
        valueView.setSingleLine(false);
        valueView.setTextIsSelectable(true);
        addMetadataRowView(container, labelRes, valueView, 1.6f);
    }

    private void addMetadataRowView(
            LinearLayout container,
            int labelRes,
            View valueView,
            float valueWeight
    ) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        int vertical = Math.round(4 * getResources().getDisplayMetrics().density);
        row.setPadding(0, vertical, 0, vertical);

        TextView label = new TextView(requireContext());
        label.setText(labelRes);
        label.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        label.setTextSize(13);
        label.setSingleLine(false);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                valueWeight
        );

        row.addView(label, labelParams);
        row.addView(valueView, valueParams);
        container.addView(row);
    }

    private void requestEdit(TrackEdit edit) {
        if (edit.metadataChanged) {
            requestMetadataEdit(edit);
        } else {
            requestRenameOnly(edit);
        }
    }

    private void requestRenameOnly(TrackEdit edit) {
        Track track = edit.track;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED) {
                pendingEdit = edit;
                writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            } else {
                performEdit(edit);
            }
            return;
        }

        Uri uri = Uri.parse(track.contentUri);
        try {
            if (updateDisplayName(uri, edit.newName)) {
                onRenamed(track);
                return;
            }
        } catch (RecoverableSecurityException exception) {
            pendingEdit = edit;
            renameLauncher.launch(new IntentSenderRequest.Builder(
                    exception.getUserAction().getActionIntent().getIntentSender()
            ).build());
            return;
        } catch (SecurityException exception) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT)
                        .show();
                return;
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            launchWriteRequest(edit, R.string.rename_failed);
            return;
        }

        Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT).show();
    }

    private void requestMetadataEdit(TrackEdit edit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED) {
                pendingEdit = edit;
                writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            } else {
                performEdit(edit);
            }
            return;
        }

        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            try {
                updateDisplayName(
                        Uri.parse(edit.track.contentUri),
                        edit.track.displayName == null ? "" : edit.track.displayName
                );
                performEdit(edit);
            } catch (RecoverableSecurityException exception) {
                pendingEdit = edit;
                renameLauncher.launch(new IntentSenderRequest.Builder(
                        exception.getUserAction().getActionIntent().getIntentSender()
                ).build());
            } catch (SecurityException exception) {
                Toast.makeText(requireContext(), R.string.metadata_failed, Toast.LENGTH_SHORT)
                        .show();
            }
            return;
        }

        launchWriteRequest(edit, R.string.metadata_failed);
    }

    private void launchWriteRequest(TrackEdit edit, int errorRes) {
        try {
            PendingIntent writeRequest = MediaStore.createWriteRequest(
                    requireContext().getContentResolver(),
                    Collections.singletonList(Uri.parse(edit.track.contentUri))
            );
            pendingEdit = edit;
            renameLauncher.launch(
                    new IntentSenderRequest.Builder(writeRequest.getIntentSender()).build()
            );
        } catch (RuntimeException exception) {
            Toast.makeText(requireContext(), errorRes, Toast.LENGTH_SHORT).show();
        }
    }

    private void performEdit(TrackEdit edit) {
        if (edit.metadataChanged) {
            Toast.makeText(requireContext(), R.string.metadata_saving, Toast.LENGTH_SHORT)
                    .show();
            metadataEditor.apply(
                    edit.track,
                    edit.newName,
                    edit.title,
                    edit.artist,
                    edit.album,
                    new MetadataEditor.Callback() {
                        @Override
                        public void onComplete() {
                            if (!isAdded()) {
                                return;
                            }
                            Toast.makeText(
                                    requireContext(),
                                    R.string.metadata_saved,
                                    Toast.LENGTH_SHORT
                            ).show();
                            viewModel.rescan();
                        }

                        @Override
                        public void onError(String message) {
                            if (!isAdded()) {
                                return;
                            }
                            new MaterialAlertDialogBuilder(requireContext())
                                    .setTitle(R.string.metadata_failed)
                                    .setMessage(message)
                                    .setPositiveButton(R.string.backup_close, null)
                                    .show();
                        }
                    }
            );
            return;
        }
        renameDirectly(edit.track, edit.newName);
    }

    private void renameDirectly(Track track, String newName) {
        try {
            if (updateDisplayName(Uri.parse(track.contentUri), newName)) {
                onRenamed(track);
            } else {
                Toast.makeText(requireContext(), R.string.rename_failed, Toast.LENGTH_SHORT)
                        .show();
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

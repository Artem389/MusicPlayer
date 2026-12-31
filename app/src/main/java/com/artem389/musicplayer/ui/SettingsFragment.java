package com.artem389.musicplayer.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.artem389.musicplayer.BuildConfig;
import com.artem389.musicplayer.MusicPlayerApp;
import com.artem389.musicplayer.R;
import com.artem389.musicplayer.StatisticsActivity;
import com.artem389.musicplayer.data.AudioScanner;
import com.artem389.musicplayer.data.BackupManager;
import com.artem389.musicplayer.data.SettingsRepository;
import com.artem389.musicplayer.data.UpdateManager;
import com.artem389.musicplayer.databinding.FragmentSettingsBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.List;

public class SettingsFragment extends Fragment {
    private static final int[] NOTIFICATION_TIMEOUTS = {0, 1, 5, 15, 30, 60};

    private FragmentSettingsBinding binding;
    private SettingsRepository settingsRepository;
    private BackupManager backupManager;
    private UpdateManager updateManager;
    private AlertDialog progressDialog;
    private TextView progressMessage;
    private LinearProgressIndicator progressBar;
    private int exportScope = BackupManager.EXPORT_ALL;

    private final ActivityResultLauncher<Uri> exportTreeLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocumentTree(),
                    uri -> {
                        if (uri != null) {
                            takePermission(uri, true);
                            startExport(uri);
                        }
                    }
            );

    private final ActivityResultLauncher<Uri> importTreeLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocumentTree(),
                    uri -> {
                        if (uri != null) {
                            takePermission(uri, false);
                            startImport(uri);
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
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        MusicPlayerApp app = (MusicPlayerApp) requireActivity().getApplication();
        settingsRepository = app.getSettingsRepository();
        backupManager = app.getBackupManager();
        updateManager = new UpdateManager(requireContext());
        binding.ignoredExtensions.setText(settingsRepository.getIgnoredExtensionsCsv());
        binding.moveToOtherPattern.setText(settingsRepository.getMoveToOtherPattern());
        binding.versionText.setText(getString(R.string.version_format, BuildConfig.VERSION_NAME));
        setupNotificationTimeout();

        binding.exportButton.setOnClickListener(v -> showExportScopeDialog());
        binding.importButton.setOnClickListener(v -> importTreeLauncher.launch(null));
        binding.checkUpdatesButton.setOnClickListener(v -> checkForUpdates());
        binding.statisticsButton.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), StatisticsActivity.class))
        );

        binding.saveButton.setOnClickListener(v -> {
            String raw = binding.ignoredExtensions.getText() == null
                    ? ""
                    : binding.ignoredExtensions.getText().toString();
            String movePattern = binding.moveToOtherPattern.getText() == null
                    ? ""
                    : binding.moveToOtherPattern.getText().toString();
            if (!movePattern.trim().isEmpty()
                    && AudioScanner.moveRuleTerms(movePattern).isEmpty()) {
                binding.moveOtherInputLayout.setError(
                        getString(R.string.settings_move_other_error_empty)
                );
                return;
            }
            binding.moveOtherInputLayout.setError(null);
            settingsRepository.setIgnoredExtensions(raw);
            settingsRepository.setMoveToOtherPattern(movePattern);
            Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show();
            new ViewModelProvider(requireActivity()).get(LibraryViewModel.class).rescan();
        });
    }

    private void setupNotificationTimeout() {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(
                requireContext(),
                R.array.notification_timeout_labels,
                android.R.layout.simple_spinner_item
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        binding.notificationTimeout.setAdapter(adapter);

        int currentMinutes = settingsRepository.getNotificationTimeoutMinutes();
        int selectedIndex = 0;
        for (int i = 0; i < NOTIFICATION_TIMEOUTS.length; i++) {
            if (NOTIFICATION_TIMEOUTS[i] == currentMinutes) {
                selectedIndex = i;
                break;
            }
        }
        binding.notificationTimeout.setSelection(selectedIndex, false);
        binding.notificationTimeout.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < NOTIFICATION_TIMEOUTS.length) {
                    settingsRepository.setNotificationTimeoutMinutes(
                            NOTIFICATION_TIMEOUTS[position]
                    );
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void checkForUpdates() {
        Toast.makeText(requireContext(), R.string.update_checking, Toast.LENGTH_SHORT).show();
        updateManager.checkForUpdate((update, error) -> {
            if (!isAdded() || binding == null) {
                return;
            }
            if (error != null) {
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.update_error)
                        .setMessage(error)
                        .setPositiveButton(R.string.update_close, null)
                        .show();
                return;
            }
            if (update == null) {
                Toast.makeText(requireContext(), R.string.update_not_found, Toast.LENGTH_SHORT)
                        .show();
                return;
            }
            UpdateFlow.show(requireActivity(), update);
        });
    }

    private void takePermission(Uri uri, boolean write) {
        int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                | (write ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
        try {
            requireContext().getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (SecurityException ignored) {
            // Some providers do not support persistable permissions; the current grant is enough.
        }
    }

    private void showExportScopeDialog() {
        final String[] options = {
                getString(R.string.backup_export_music),
                getString(R.string.backup_export_hidden),
                getString(R.string.backup_export_other),
                getString(R.string.backup_export_lyrics),
                getString(R.string.backup_export_settings)
        };
        final int[] flags = {
                BackupManager.EXPORT_MUSIC,
                BackupManager.EXPORT_HIDDEN,
                BackupManager.EXPORT_OTHER,
                BackupManager.EXPORT_TEXTS,
                BackupManager.EXPORT_SETTINGS
        };
        final boolean[] checked = {true, true, true, true, true};
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.backup_export_choose)
                .setMultiChoiceItems(options, checked, (d, which, isChecked) ->
                        checked[which] = isChecked
                )
                .setPositiveButton(R.string.backup_export_start, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int selected = 0;
            for (int i = 0; i < checked.length; i++) {
                if (checked[i]) {
                    selected |= flags[i];
                }
            }
            if (selected == 0) {
                Toast.makeText(
                        requireContext(),
                        R.string.backup_export_empty,
                        Toast.LENGTH_SHORT
                ).show();
                return;
            }
            exportScope = selected;
            dialog.dismiss();
            exportTreeLauncher.launch(null);
        });
    }

    private void startExport(Uri uri) {
        showProgress(getString(R.string.backup_export));
        backupManager.exportBackup(uri, exportScope, backupListener());
    }

    private void startImport(Uri uri) {
        showProgress(getString(R.string.backup_import));
        backupManager.importBackup(uri, backupListener());
    }

    private BackupManager.Listener backupListener() {
        return new BackupManager.Listener() {
            @Override
            public void onProgress(String message, int current, int total) {
                if (binding == null || progressDialog == null) {
                    return;
                }
                if (progressMessage != null) {
                    progressMessage.setText(message);
                }
                if (progressBar != null) {
                    progressBar.setIndeterminate(false);
                    progressBar.setMax(Math.max(1, total));
                    progressBar.setProgress(Math.max(0, Math.min(current, total)));
                }
            }

            @Override
            public void onComplete(String message, List<String> failedFiles) {
                if (!isAdded()) {
                    return;
                }
                dismissProgress();
                if (failedFiles == null || failedFiles.isEmpty()) {
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                    return;
                }
                StringBuilder list = new StringBuilder();
                for (int i = 0; i < failedFiles.size(); i++) {
                    if (i > 0) {
                        list.append('\n');
                    }
                    list.append(failedFiles.get(i));
                }
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.backup_export_partial_title)
                        .setMessage(getString(
                                R.string.backup_export_failed_count,
                                failedFiles.size(),
                                list.toString()
                        ))
                        .setPositiveButton(R.string.backup_close, null)
                        .show();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) {
                    return;
                }
                dismissProgress();
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.backup_error)
                        .setMessage(message)
                        .setPositiveButton(R.string.backup_close, null)
                        .show();
            }
        };
    }

    private void showProgress(String message) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_progress, null);
        progressMessage = view.findViewById(R.id.progressMessage);
        progressBar = view.findViewById(R.id.progressBar);
        progressMessage.setText(message);
        progressBar.setIndeterminate(true);

        progressDialog = new MaterialAlertDialogBuilder(requireContext())
                .setView(view)
                .setCancelable(false)
                .create();
        progressDialog.show();
    }

    private void dismissProgress() {
        if (progressDialog != null) {
            progressDialog.dismiss();
            progressDialog = null;
        }
        progressMessage = null;
        progressBar = null;
    }

    @Override
    public void onDestroyView() {
        dismissProgress();
        super.onDestroyView();
        binding = null;
    }
}
